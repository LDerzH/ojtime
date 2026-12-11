package com.ojtime.web.coin;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.coin.dto.CheckinLuckBindingRequest;
import com.ojtime.web.coin.dto.CheckinUserLuckVO;
import com.ojtime.web.coin.entity.CheckinUserLuck;
import com.ojtime.web.coin.mapper.CheckinUserLuckMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 站长设置：用户运势绑定服务。
 *
 * <p><b>仅站点所有者可维护</b>（权限判定在 Controller 层按 owner 身份完成）。
 * 提供绑定列表 / 新增 / 编辑 / 删除 / 生效解析。</p>
 */
@Service
public class CheckinLuckBindingService {

    private final CheckinUserLuckMapper mapper;
    private final UserMapper userMapper;

    public CheckinLuckBindingService(CheckinUserLuckMapper mapper, UserMapper userMapper) {
        this.mapper = mapper;
        this.userMapper = userMapper;
    }

    /** 当天一次性绑定优先，组内等概率抽取。没有绑定时由签到服务抽取内置运势。 */
    public CheckinUserLuck resolve(Long userId, LocalDate date) {
        if (userId == null || date == null) return null;
        List<CheckinUserLuck> candidates = matchingBindings(userId, date, null);
        if (candidates.isEmpty()) return null;
        List<CheckinUserLuck> dated = candidates.stream()
                .filter(binding -> "ONCE".equals(binding.getMode()))
                .toList();
        List<CheckinUserLuck> pool = dated.isEmpty() ? candidates : dated;
        return pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
    }

    /** 旧签到记录没有保存文案，按已记录档位稳定回显。 */
    public CheckinUserLuck findRecordedLuck(Long userId, LocalDate date, int luck) {
        return matchingBindings(userId, date, luck).stream().findFirst().orElse(null);
    }

    private List<CheckinUserLuck> matchingBindings(Long userId, LocalDate date, Integer luck) {
        return mapper.selectList(new LambdaQueryWrapper<CheckinUserLuck>()
                .eq(CheckinUserLuck::getUserId, userId)
                .eq(CheckinUserLuck::getEnabled, true)
                .eq(luck != null, CheckinUserLuck::getTierValue, luck)
                .and(w -> w.eq(CheckinUserLuck::getMode, "ONCE")
                        .eq(CheckinUserLuck::getTargetDate, date)
                        .or().eq(CheckinUserLuck::getMode, "PERMANENT"))
                .orderByAsc(CheckinUserLuck::getMode, CheckinUserLuck::getId));
    }

    /** 绑定列表（可按 user_id 过滤）。 */
    public List<CheckinUserLuckVO> list(Long userId) {
        LambdaQueryWrapper<CheckinUserLuck> w = new LambdaQueryWrapper<CheckinUserLuck>()
                .orderByDesc(CheckinUserLuck::getId);
        if (userId != null) {
            w.eq(CheckinUserLuck::getUserId, userId);
        }
        List<CheckinUserLuck> rows = mapper.selectList(w);
        List<CheckinUserLuckVO> out = new ArrayList<>(rows.size());
        for (CheckinUserLuck r : rows) {
            out.add(toVO(r));
        }
        return out;
    }

    /** 新增绑定。 */
    @Transactional
    public CheckinUserLuckVO create(CheckinLuckBindingRequest req, Long operatorId) {
        CheckinUserLuck e = fromRequest(req);
        e.setCreatedBy(operatorId);
        mapper.insert(e);
        return toVO(mapper.selectById(e.getId()));
    }

    /** 编辑绑定。 */
    @Transactional
    public CheckinUserLuckVO update(Long id, CheckinLuckBindingRequest req, Long operatorId) {
        CheckinUserLuck exist = mapper.selectById(id);
        if (exist == null) {
            throw new ResourceNotFoundException("绑定不存在");
        }
        CheckinUserLuck e = fromRequest(req);
        e.setId(id);
        e.setCreatedBy(exist.getCreatedBy());
        mapper.updateById(e);
        return toVO(mapper.selectById(id));
    }

    /** 删除绑定。 */
    @Transactional
    public void delete(Long id) {
        CheckinUserLuck exist = mapper.selectById(id);
        if (exist == null) {
            throw new ResourceNotFoundException("绑定不存在");
        }
        mapper.deleteById(id);
    }

    // ---------------- 内部工具 ----------------

    private CheckinUserLuck fromRequest(CheckinLuckBindingRequest req) {
        if (req == null || req.userId() == null) {
            throw new IllegalArgumentException("用户 ID 不能为空");
        }
        if (userMapper.selectById(req.userId()) == null) {
            throw new IllegalArgumentException("用户 ID " + req.userId() + " 不存在");
        }
        if (req.tierName() == null || req.tierName().isBlank()) {
            throw new IllegalArgumentException("运势名称不能为空");
        }
        String mode = req.mode() == null ? "PERMANENT" : req.mode().trim().toUpperCase();
        if (!mode.equals("PERMANENT") && !mode.equals("ONCE")) {
            throw new IllegalArgumentException("模式只能为 PERMANENT 或 ONCE");
        }
        LocalDate targetDate = null;
        if (mode.equals("ONCE")) {
            if (req.targetDate() == null || req.targetDate().isBlank()) {
                throw new IllegalArgumentException("一次性绑定必须指定日期");
            }
            try {
                targetDate = LocalDate.parse(req.targetDate().trim());
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("日期格式须为 yyyy-MM-dd");
            }
        }
        int tierValue = req.tierValue() == null ? 100 : req.tierValue();
        if (tierValue < 0 || (tierValue > 6 && tierValue < 100)) {
            throw new IllegalArgumentException("档位值须为 0~6（内置）或 ≥100（自定义）");
        }
        CheckinUserLuck e = new CheckinUserLuck();
        e.setUserId(req.userId());
        e.setTierValue(tierValue);
        e.setTierName(req.tierName().trim());
        e.setTierColor(req.tierColor() == null || req.tierColor().isBlank() ? null : req.tierColor().trim());
        e.setTierDesc(req.tierDesc() == null || req.tierDesc().isBlank() ? null : req.tierDesc().trim());
        e.setMode(mode);
        e.setTargetDate(targetDate);
        e.setEnabled(req.enabled() == null ? Boolean.TRUE : req.enabled());
        e.setRemark(req.remark() == null || req.remark().isBlank() ? null : req.remark().trim());
        return e;
    }

    private CheckinUserLuckVO toVO(CheckinUserLuck r) {
        CheckinUserLuckVO vo = new CheckinUserLuckVO();
        vo.setId(r.getId());
        vo.setUserId(r.getUserId());
        vo.setUsername(usernameOf(r.getUserId()));
        vo.setTierValue(r.getTierValue());
        vo.setTierName(r.getTierName());
        vo.setTierColor(r.getTierColor());
        vo.setTierDesc(r.getTierDesc());
        vo.setMode(r.getMode());
        vo.setTargetDate(r.getTargetDate() == null ? null : r.getTargetDate().toString());
        vo.setEnabled(r.getEnabled());
        vo.setRemark(r.getRemark());
        vo.setCreatedAt(r.getCreatedAt() == null ? null : r.getCreatedAt().toString());
        return vo;
    }

    private String usernameOf(Long userId) {
        if (userId == null) {
            return null;
        }
        try {
            User u = userMapper.selectById(userId);
            return u == null ? null : u.getUsername();
        } catch (Exception e) {
            return null;
        }
    }
}
