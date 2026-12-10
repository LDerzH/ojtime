package com.ojtime.web.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

/**
 * 存储路径配置。
 *
 * <p>对应 application.yml 的 ojtime.storage 前缀。</p>
 * <ul>
 *   <li>root：存储根目录（题目数据 / 提交源码），默认 /home/ubuntu/ojtime/data</li>
 * </ul>
 */
@Component
@ConfigurationProperties(prefix = "ojtime.storage")
public class StorageProperties {

    /** 存储根目录 */
    private String root = "/home/ubuntu/ojtime/data";

    public String getRoot() {
        return root;
    }

    public void setRoot(String root) {
        this.root = root;
    }

    /** 根目录 Path */
    public Path rootPath() {
        return Path.of(root);
    }

    /** 解析相对路径为绝对 Path（防越界，仅拼接，不做校验） */
    public Path resolve(String relative) {
        return rootPath().resolve(relative);
    }
}
