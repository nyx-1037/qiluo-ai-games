package com.qiluo.common.exception.user;

/**
 * 验证码错误异常类
 * 
 * @author qiluo
 */
public class CaptchaException extends UserException
{
    private static final long serialVersionUID = 1L;

    public CaptchaException()
    {
        super("user.jcaptcha.error", null);
    }
}
