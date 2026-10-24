package com.qiluo.system.domain;

import java.util.Date;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.qiluo.common.core.domain.BaseEntity;

/**
 * 限流日志对象 sys_rate_limit_log（验证码挑战 / 临时封禁 / 黑名单拒绝事件）
 *
 * @author qiluo
 */
public class SysRateLimitLog extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 事件类型：验证码挑战 */
    public static final String TYPE_CAPTCHA = "1";
    /** 事件类型：临时封禁 */
    public static final String TYPE_BAN = "2";
    /** 事件类型：黑名单拒绝 */
    public static final String TYPE_BLACKLIST = "3";

    /** 日志ID */
    private Long logId;

    /** 事件类型（1验证码挑战 2临时封禁 3黑名单拒绝） */
    private String type;

    /** 触发用户（匿名空） */
    private String userName;

    /** 触发IP */
    private String ipaddr;

    /** 请求URI */
    private String uri;

    /** 事件描述 */
    private String msg;

    /** 事件时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date logTime;

    public Long getLogId()
    {
        return logId;
    }

    public void setLogId(Long logId)
    {
        this.logId = logId;
    }

    public String getType()
    {
        return type;
    }

    public void setType(String type)
    {
        this.type = type;
    }

    public String getUserName()
    {
        return userName;
    }

    public void setUserName(String userName)
    {
        this.userName = userName;
    }

    public String getIpaddr()
    {
        return ipaddr;
    }

    public void setIpaddr(String ipaddr)
    {
        this.ipaddr = ipaddr;
    }

    public String getUri()
    {
        return uri;
    }

    public void setUri(String uri)
    {
        this.uri = uri;
    }

    public String getMsg()
    {
        return msg;
    }

    public void setMsg(String msg)
    {
        this.msg = msg;
    }

    public Date getLogTime()
    {
        return logTime;
    }

    public void setLogTime(Date logTime)
    {
        this.logTime = logTime;
    }
}
