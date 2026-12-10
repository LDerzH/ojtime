package com.ojtime.web.mail;

/**
 * 邮件服务未配置/未启用异常（映射 HTTP 400）。
 *
 * <p>站长尚未填写 SMTP 配置时，调用发信接口应得到明确、友好的提示，
 * 而不是 500 或底层 {@code MailException} 堆栈。</p>
 */
public class MailNotConfiguredException extends RuntimeException {

    public MailNotConfiguredException(String message) {
        super(message);
    }
}
