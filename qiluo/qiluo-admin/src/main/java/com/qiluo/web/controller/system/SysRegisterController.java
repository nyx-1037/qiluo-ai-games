package com.qiluo.web.controller.system;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import com.qiluo.common.annotation.Anonymous;
import com.qiluo.common.core.controller.BaseController;
import com.qiluo.common.core.domain.AjaxResult;
import com.qiluo.common.core.domain.model.LoginBody;
import com.qiluo.common.utils.StringUtils;
import com.qiluo.framework.web.service.SysRegisterService;
import com.qiluo.system.service.ISysConfigService;

/**
 * 开放注册（匿名访问；是否可用由 sys_config 的 sys.account.registerEnabled 控制）
 *
 * @author qiluo
 */
@RestController
public class SysRegisterController extends BaseController
{
    /** 注册功能开关的参数键 */
    private static final String REGISTER_ENABLED_KEY = "sys.account.registerEnabled";

    @Autowired
    private SysRegisterService registerService;

    @Autowired
    private ISysConfigService configService;

    /**
     * 自助注册
     */
    @Anonymous
    @PostMapping("/register")
    public AjaxResult register(@RequestBody LoginBody registerBody)
    {
        if (!"true".equals(configService.selectConfigByKey(REGISTER_ENABLED_KEY)))
        {
            return error("当前系统没有开启注册功能！");
        }
        String msg = registerService.register(registerBody);
        return StringUtils.isEmpty(msg) ? success() : error(msg);
    }
}
