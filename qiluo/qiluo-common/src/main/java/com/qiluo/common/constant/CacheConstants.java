package com.qiluo.common.constant;

/**
 * 缓存的key 常量
 * 
 * @author qiluo
 */
public class CacheConstants
{
    /**
     * 登录用户 redis key
     */
    public static final String LOGIN_TOKEN_KEY = "login_tokens:";

    /**
     * 滑块验证码校验凭证 redis key
     */
    public static final String CAPTCHA_TICKET_KEY = "captcha:ticket:";

    /**
     * 参数管理 cache key
     */
    public static final String SYS_CONFIG_KEY = "sys_config:";

    /**
     * 字典管理 cache key
     */
    public static final String SYS_DICT_KEY = "sys_dict:";

    /**
     * 限流 redis key
     */
    public static final String RATE_LIMIT_KEY = "rate_limit:";

    /**
     * 分层限流窗口计数 redis key（rate_limit:win:u:{userId}:{yyyyMMddHHmm} / rate_limit:win:ip:{ip}:{yyyyMMddHHmm}）
     */
    public static final String RATE_LIMIT_WIN_KEY = "rate_limit:win:";

    /**
     * 分层限流临时封禁 redis key（rate_limit:ban:u:{userId} / rate_limit:ban:ip:{ip}）
     */
    public static final String RATE_LIMIT_BAN_KEY = "rate_limit:ban:";

    /**
     * 分层限流验证码信任期 redis key（rate_limit:pass:u:{userId} / rate_limit:pass:ip:{ip}）
     */
    public static final String RATE_LIMIT_PASS_KEY = "rate_limit:pass:";

    /**
     * 登录账户密码错误次数 redis key
     */
    public static final String PWD_ERR_CNT_KEY = "pwd_err_cnt:";

    /**
     * 游戏对局在场心跳 redis key（game:presence:{matchId}）
     */
    public static final String GAME_PRESENCE_KEY = "game:presence:";

    /**
     * 房间离场原因回显 redis key（game:room:tombstone:{userId}）
     */
    public static final String GAME_ROOM_TOMBSTONE_KEY = "game:room:tombstone:";
}
