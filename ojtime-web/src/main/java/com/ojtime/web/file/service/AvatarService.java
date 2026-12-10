package com.ojtime.web.file.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ojtime.web.file.dto.FileUploadVO;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 头像服务（135）：复用 {@link FileService} 上传（scope = avatar），并写入
 * {@code users.avatar_file_id}。
 *
 * <p>已有头像被替换时，旧 {@code file_object} 记录<b>不删除</b>（软保留，避免他人缓存旧 URL 裂图；
 * 一期不做引用 GC）。</p>
 */
@Service
public class AvatarService {

    private final FileService fileService;
    private final UserMapper userMapper;

    public AvatarService(FileService fileService, UserMapper userMapper) {
        this.fileService = fileService;
        this.userMapper = userMapper;
    }

    /**
     * 上传并设为头像。
     *
     * <p>阶段207 被动审核：上传后立即生效并公开展示，管理员可事后主动检查并下架。
     * 用户重新上传时清空历史下架标记（给一次改正机会）。</p>
     *
     * @return {@code {avatarUrl, fileId}}
     */
    @Transactional
    public Map<String, Object> setAvatar(Long userId, MultipartFile file) {
        FileUploadVO vo = fileService.upload(userId, file, "avatar");
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getAvatarFileId, vo.getId())
                // 重新上传即清除下架标记，新头像默认展示
                .set(User::getAvatarRejectedAt, null)
                .set(User::getAvatarRejectReason, null));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("avatarUrl", vo.getUrl());
        res.put("fileId", vo.getId());
        return res;
    }

    /** 清除头像（{@code avatar_file_id = NULL}）。 */
    @Transactional
    public void clearAvatar(Long userId) {
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getAvatarFileId, null));
    }
}
