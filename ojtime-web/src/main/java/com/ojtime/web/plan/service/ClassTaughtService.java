package com.ojtime.web.plan.service;

import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.plan.dto.TaughtKpRow;
import com.ojtime.web.plan.dto.TaughtMarkVO;
import com.ojtime.web.plan.dto.TaughtUpsertRequest;
import com.ojtime.web.plan.entity.Kp;
import com.ojtime.web.plan.mapper.ClassKpTaughtMapper;
import com.ojtime.web.plan.mapper.KpMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 上课勾选服务（方案 §2.3 / §3.3 ⑦）—— B3。
 *
 * <ul>
 *   <li>勾选幂等：(class_id, kp_id) upsert，重复勾选刷新 taught_at / operator；</li>
 *   <li>replace=true 全量替换本次课清单（旧记录删除，<b>不收回</b>学生已开放状态）；</li>
 *   <li>事务内对全班学生按 id 升序逐个加咨询锁并跑
 *       {@link StudentKpStateService#openDownstream}，自动开放满足条件的未学格子；</li>
 *   <li>多班讲授并集查询 {@link #taughtKpIdsOfStudent} 供 B4 推题引擎复用。</li>
 * </ul>
 */
@Service
public class ClassTaughtService {

    private final ClassKpTaughtMapper taughtMapper;
    private final ClazzMapper clazzMapper;
    private final KpMapper kpMapper;
    private final UserMapper userMapper;
    private final StudentKpStateService stateService;

    public ClassTaughtService(ClassKpTaughtMapper taughtMapper,
                              ClazzMapper clazzMapper,
                              KpMapper kpMapper,
                              UserMapper userMapper,
                              StudentKpStateService stateService) {
        this.taughtMapper = taughtMapper;
        this.clazzMapper = clazzMapper;
        this.kpMapper = kpMapper;
        this.userMapper = userMapper;
        this.stateService = stateService;
    }

    /** 某班已讲授知识点清单（含讲授时间 / 操作人）。 */
    public List<TaughtKpRow> listTaught(Long classId) {
        PermissionService.requireAny(PermKeys.PLAN_TEACH_MANAGE, PermKeys.PLAN_BOARD_VIEW);
        requireClazz(classId);
        return taughtMapper.listTaught(classId);
    }

    /**
     * 学生所在全部班级已讲授知识点的并集（方案 §2.3）。
     * 内部工具方法，不做权限校验（调用方负责鉴权）；B4 推题引擎直接复用。
     */
    public Set<Long> taughtKpIdsOfStudent(Long studentId) {
        return new HashSet<>(taughtMapper.taughtKpIdsByStudent(studentId));
    }

    /** 勾选本次课讲授知识点；提交后逐学生触发下游开放检查。 */
    @Audit(action = "plan.taught.mark", targetType = "clazz", idArg = 0)
    @Transactional
    public TaughtMarkVO markTaught(Long classId, TaughtUpsertRequest req, CurrentUser operator) {
        PermissionService.require(PermKeys.PLAN_TEACH_MANAGE, "仅教练/管理员可登记上课讲授");
        Clazz clazz = requireClazz(classId);
        if (req == null || req.getKpIds() == null || req.getKpIds().isEmpty()) {
            throw new IllegalArgumentException("kpIds 不能为空");
        }
        List<Long> kpIds = new ArrayList<>(new LinkedHashSet<>(req.getKpIds()));
        List<Kp> kps = kpMapper.selectBatchIds(kpIds);
        Map<Long, Kp> alive = kps.stream()
                .filter(k -> !Boolean.TRUE.equals(k.getDeleted()))
                .collect(Collectors.toMap(Kp::getId, Function.identity()));
        for (Long id : kpIds) {
            if (!alive.containsKey(id)) {
                throw new IllegalArgumentException("知识点不存在或已删除：" + id);
            }
        }

        boolean replace = Boolean.TRUE.equals(req.getReplace());
        int replacedDeleted = 0;
        if (replace) {
            replacedDeleted = taughtMapper.deleteForReplace(classId, kpIds);
        }

        OffsetDateTime taughtAt = req.getTaughtAt() == null ? OffsetDateTime.now() : req.getTaughtAt();
        for (Long kpId : kpIds) {
            taughtMapper.upsert(classId, kpId, taughtAt, operator.id());
        }

        TaughtMarkVO vo = new TaughtMarkVO();
        vo.setClassId(classId);
        vo.setClassName(clazz.getName());
        vo.setUpserted(kpIds.size());
        vo.setReplacedDeleted(replacedDeleted);

        // 逐学生开放检查（升序获锁；同一大事务，咨询锁随事务提交统一释放）
        List<Long> studentIds = taughtMapper.studentIdsOfClass(classId);
        vo.setStudentsChecked(studentIds.size());
        int openedCells = 0;
        Map<Long, User> userById = userMapper.selectBatchIds(studentIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        for (Long sid : studentIds) {
            List<Long> opened = stateService.openDownstreamLocked(
                    sid, kpIds, operator.id(), "上课勾选触发下游开放（班级 #" + classId + "）");
            if (!opened.isEmpty()) {
                openedCells += opened.size();
                TaughtMarkVO.OpenedByStudent o = new TaughtMarkVO.OpenedByStudent(sid, opened);
                User u = userById.get(sid);
                if (u != null) {
                    o.setUsername(u.getUsername());
                    o.setRealname(u.getRealname());
                }
                vo.getOpened().add(o);
            }
        }
        vo.setOpenedCells(openedCells);
        return vo;
    }

    private Clazz requireClazz(Long classId) {
        if (classId == null) {
            throw new IllegalArgumentException("班级 id 不能为空");
        }
        Clazz clazz = clazzMapper.selectById(classId);
        if (clazz == null || Boolean.TRUE.equals(clazz.getDeleted())) {
            throw new IllegalArgumentException("班级不存在或已删除：" + classId);
        }
        return clazz;
    }
}
