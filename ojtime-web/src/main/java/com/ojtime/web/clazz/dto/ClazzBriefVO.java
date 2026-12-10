package com.ojtime.web.clazz.dto;

/**
 * 教学班简要信息（阶段49）：供实名认证表单「选班级」下拉使用。
 *
 * <p>只暴露 id / 名称 / 所属年级，避免把班级详情（加入码、成员等）泄露给未实名用户。</p>
 */
public class ClazzBriefVO {

    private Long id;

    private String name;

    private Long gradeId;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Long getGradeId() {
        return gradeId;
    }

    public void setGradeId(Long gradeId) {
        this.gradeId = gradeId;
    }
}
