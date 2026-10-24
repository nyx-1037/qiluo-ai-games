package com.qiluo.framework.web.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import com.qiluo.common.constant.Constants;
import com.qiluo.common.constant.UserConstants;
import com.qiluo.common.core.domain.entity.SysUser;
import com.qiluo.common.core.domain.model.LoginBody;
import com.qiluo.common.utils.SecurityUtils;
import com.qiluo.common.utils.StringUtils;
import com.qiluo.framework.manager.AsyncManager;
import com.qiluo.framework.manager.factory.AsyncFactory;
import com.qiluo.system.service.ISysUserService;

/**
 * 注册业务处理（仅插 sys_user 单表、不挂角色，角色由管理员后续分配）
 *
 * @author qiluo
 */
@Component
public class SysRegisterService
{
    @Autowired
    private ISysUserService userService;

    @Autowired
    private SysLoginService loginService;

    /**
     * 注册：返回空串表示成功，否则为失败原因
     */
    public String register(LoginBody registerBody)
    {
        String msg = "";
        String username = registerBody.getUsername();
        String password = registerBody.getPassword();
        // 验证码开关（sys.account.captchaEnabled）与登录共用同一套滑块 ticket 校验
        loginService.validateCaptcha(username, registerBody.getCode(), registerBody.getUuid());

        if (StringUtils.isEmpty(username))
        {
            msg = "用户名不能为空";
        }
        else if (StringUtils.isEmpty(password))
        {
            msg = "用户密码不能为空";
        }
        else if (username.length() < UserConstants.USERNAME_MIN_LENGTH
                || username.length() > UserConstants.USERNAME_MAX_LENGTH)
        {
            msg = "账户长度必须在 2 到 20 个字符之间";
        }
        else if (password.length() < UserConstants.PASSWORD_MIN_LENGTH
                || password.length() > UserConstants.PASSWORD_MAX_LENGTH)
        {
            msg = "密码长度必须在 5 到 20 个字符之间";
        }
        else
        {
            SysUser sysUser = new SysUser();
            sysUser.setUserName(username);
            sysUser.setNickName(username);
            sysUser.setPassword(SecurityUtils.encryptPassword(password));
            if (!userService.checkUserNameUnique(sysUser))
            {
                msg = "注册账号'" + username + "'已存在";
            }
            else if (userService.registerUser(sysUser) == 0)
            {
                msg = "注册失败,请联系系统管理人员";
            }
            else
            {
                AsyncManager.me().execute(AsyncFactory.recordLogininfor(username, Constants.REGISTER, "注册成功"));
            }
        }
        return msg;
    }
}
