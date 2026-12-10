package com.ojtime.web.myfile.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.myfile.dto.AdminUserFilePageVO;
import com.ojtime.web.myfile.dto.AdminUserFileVO;
import com.ojtime.web.myfile.entity.UserFile;
import com.ojtime.web.myfile.mapper.UserFileMapper;
import com.ojtime.web.myfile.mapper.UserFileShareMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 管理端「用户文件」列表服务（137 · {@code file.manage}）。
 *
 * <p>支持按上传者（用户名或 id）与「有无分享」筛选，返回上传者用户名/实名、分享数、
 * 以及顶部汇总（总文件数 / 总占用）。<b>不暴露 storage_path</b>（下载走 controller 的 download 接口）。</p>
 *
 * <p>独立于 {@link UserFileService}（136 的本人视角服务），避免改动其既有行为与单测。</p>
 */
@Service
public class AdminUserFileService {

    private final UserFileMapper fileMapper;
    private final UserFileShareMapper shareMapper;
    private final UserMapper userMapper;

    public AdminUserFileService(UserFileMapper fileMapper,
                                UserFileShareMapper shareMapper,
                                UserMapper userMapper) {
        this.fileMapper = fileMapper;
        this.shareMapper = shareMapper;
        this.userMapper = userMapper;
    }

    /**
     * 管理端分页。
     *
     * @param ownerId 指定上传者 id（优先）
     * @param owner   指定上传者：纯数字视为 id，否则按用户名精确匹配；查无此人 → 空结果
     * @param shared  null=全部；true=有分享；false=无分享
     */
    public AdminUserFilePageVO page(Long ownerId, String owner, Boolean shared, long page, long size) {
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size <= 0 ? 20 : size), 100);
        AdminUserFilePageVO vo = new AdminUserFilePageVO();
        vo.setPage(p);
        vo.setSize(s);

        Long ownerResolved = ownerId;
        if (ownerResolved == null && owner != null && !owner.isBlank()) {
            String t = owner.trim();
            if (t.matches("\\d+")) {
                ownerResolved = Long.parseLong(t);
            } else {
                User u = userMapper.selectOne(new LambdaQueryWrapper<User>()
                        .eq(User::getUsername, t).last("LIMIT 1"));
                if (u == null) {
                    // 查无此人：空结果（不报错）
                    return vo;
                }
                ownerResolved = u.getId();
            }
        }

        Map<Long, Integer> shareCounts = new HashMap<>();
        for (Map<String, Object> r : shareMapper.groupShareCounts()) {
            shareCounts.put(num(r.get("file_id")), (int) num(r.get("cnt")));
        }
        Set<Long> sharedIds = shareCounts.keySet();

        if (Boolean.TRUE.equals(shared) && sharedIds.isEmpty()) {
            return vo; // 要求「有分享」但全站无分享
        }

        LambdaQueryWrapper<UserFile> q = new LambdaQueryWrapper<UserFile>()
                .eq(UserFile::getDeleted, false)
                .eq(ownerResolved != null, UserFile::getOwnerId, ownerResolved)
                .orderByDesc(UserFile::getId);
        if (Boolean.TRUE.equals(shared)) {
            q.in(UserFile::getId, sharedIds);
        } else if (Boolean.FALSE.equals(shared) && !sharedIds.isEmpty()) {
            q.notIn(UserFile::getId, sharedIds);
        }

        Page<UserFile> result = fileMapper.selectPage(new Page<>(p, s), q);
        vo.setTotal(result.getTotal());

        // 批量取上传者信息（避免 N+1）
        Set<Long> ownerIds = result.getRecords().stream()
                .map(UserFile::getOwnerId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, User> users = ownerIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(ownerIds).stream()
                        .collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));

        for (UserFile f : result.getRecords()) {
            AdminUserFileVO item = new AdminUserFileVO();
            item.setId(f.getId());
            item.setFileName(f.getFileName());
            item.setExt(f.getExt());
            item.setMime(f.getMime());
            item.setSizeBytes(f.getSizeBytes());
            item.setCreatedAt(f.getCreatedAt());
            item.setDownloadUrl("/api/admin/my-files/" + f.getId() + "/download");
            item.setOwnerId(f.getOwnerId());
            item.setShareCount(shareCounts.getOrDefault(f.getId(), 0));
            User u = f.getOwnerId() == null ? null : users.get(f.getOwnerId());
            if (u != null) {
                item.setOwnerName(u.getUsername());
                item.setOwnerRealname(u.getRealname());
            }
            vo.getItems().add(item);
        }

        Collection<Long> include = Boolean.TRUE.equals(shared) ? sharedIds : null;
        Collection<Long> exclude = Boolean.FALSE.equals(shared) ? sharedIds : null;
        vo.setTotalBytes(fileMapper.sumSizeFiltered(ownerResolved, include, exclude));
        return vo;
    }

    private static long num(Object o) {
        return o == null ? 0L : ((Number) o).longValue();
    }
}
