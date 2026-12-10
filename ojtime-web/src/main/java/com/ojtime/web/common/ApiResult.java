package com.ojtime.web.common;

/**
 * 统一 API 响应体。
 *
 * @param <T> 数据载荷类型
 */
public class ApiResult<T> {

    /** 0 表示成功，非 0 表示业务错误码 */
    private int code;
    /** 提示信息 */
    private String message;
    /** 数据载荷 */
    private T data;

    public ApiResult() {
    }

    public ApiResult(int code, String message, T data) {
        this.code = code;
        this.message = message;
        this.data = data;
    }

    public static <T> ApiResult<T> ok(T data) {
        return new ApiResult<>(0, "ok", data);
    }

    public static <T> ApiResult<T> error(int code, String message) {
        return new ApiResult<>(code, message, null);
    }

    public int getCode() {
        return code;
    }

    public void setCode(int code) {
        this.code = code;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public T getData() {
        return data;
    }

    public void setData(T data) {
        this.data = data;
    }
}
