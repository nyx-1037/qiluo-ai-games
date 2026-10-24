package com.qiluo.common.constant;

/**
 * 返回状态码
 * 
 * @author qiluo
 */
public class HttpStatus
{
    /**
     * 操作成功
     */
    public static final int SUCCESS = 200;

    /**
     * 未授权
     */
    public static final int UNAUTHORIZED = 401;

    /**
     * 访问受限，授权过期
     */
    public static final int FORBIDDEN = 403;

    /**
     * 请求已被临时封禁（分层限流最高峰值）
     */
    public static final int LOCKED = 423;

    /**
     * 请求过于频繁，需要完成验证码（分层限流预警峰值）
     */
    public static final int TOO_MANY_REQUESTS = 429;

    /**
     * 系统内部错误
     */
    public static final int ERROR = 500;

    /**
     * 系统警告消息
     */
    public static final int WARN = 601;
}
