package com.qiluo.web.controller.system;

import java.io.InputStream;
import java.net.URL;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import com.qiluo.common.annotation.Log;
import com.qiluo.common.config.QiluoConfig;
import com.qiluo.common.constant.Constants;
import com.qiluo.common.core.controller.BaseController;
import com.qiluo.common.core.domain.AjaxResult;
import com.qiluo.common.core.domain.entity.SysUser;
import com.qiluo.common.core.domain.model.LoginUser;
import com.qiluo.common.core.oss.FileStorageClient;
import com.qiluo.common.core.oss.OssConfig;
import com.qiluo.common.enums.BusinessType;
import com.qiluo.common.utils.DateUtils;
import com.qiluo.common.utils.SecurityUtils;
import com.qiluo.common.utils.uuid.IdUtils;
import com.qiluo.common.utils.StringUtils;
import com.qiluo.common.utils.file.FileUploadUtils;
import com.qiluo.common.utils.file.FileUtils;
import com.qiluo.common.utils.file.MimeTypeUtils;
import com.qiluo.framework.oss.OssFactory;
import com.qiluo.framework.web.service.TokenService;
import com.qiluo.system.service.ISysUserService;

/**
 * 个人信息 业务处理
 * 
 * @author qiluo
 */
@RestController
@RequestMapping("/system/user/profile")
public class SysProfileController extends BaseController
{
    @Autowired
    private ISysUserService userService;

    @Autowired
    private TokenService tokenService;

    /**
     * 个人信息
     */
    @GetMapping
    public AjaxResult profile()
    {
        LoginUser loginUser = getLoginUser();
        SysUser user = loginUser.getUser();
        AjaxResult ajax = AjaxResult.success(user);
        ajax.put("roleGroup", userService.selectUserRoleGroup(loginUser.getUsername()));
        return ajax;
    }

    /**
     * 修改用户
     */
    @Log(title = "个人信息", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult updateProfile(@RequestBody SysUser user)
    {
        LoginUser loginUser = getLoginUser();
        SysUser currentUser = loginUser.getUser();
        currentUser.setNickName(user.getNickName());
        currentUser.setEmail(user.getEmail());
        currentUser.setPhonenumber(user.getPhonenumber());
        currentUser.setSex(user.getSex());
        if (StringUtils.isNotEmpty(user.getPhonenumber()) && !userService.checkPhoneUnique(currentUser))
        {
            return error("修改用户'" + loginUser.getUsername() + "'失败，手机号码已存在");
        }
        if (StringUtils.isNotEmpty(user.getEmail()) && !userService.checkEmailUnique(currentUser))
        {
            return error("修改用户'" + loginUser.getUsername() + "'失败，邮箱账号已存在");
        }
        if (userService.updateUserProfile(currentUser) > 0)
        {
            // 更新缓存用户信息
            tokenService.setLoginUser(loginUser);
            return success();
        }
        return error("修改个人信息异常，请联系管理员");
    }

    /**
     * 重置密码
     */
    @Log(title = "个人信息", businessType = BusinessType.UPDATE)
    @PutMapping("/updatePwd")
    public AjaxResult updatePwd(@RequestBody Map<String, String> params)
    {
        String oldPassword = params.get("oldPassword");
        String newPassword = params.get("newPassword");
        LoginUser loginUser = getLoginUser();
        Long userId = loginUser.getUserId();
        SysUser user = userService.selectUserById(userId);
        String password = user.getPassword();
        if (!SecurityUtils.matchesPassword(oldPassword, password))
        {
            return error("修改密码失败，旧密码错误");
        }
        if (SecurityUtils.matchesPassword(newPassword, password))
        {
            return error("新密码不能与旧密码相同");
        }
        newPassword = SecurityUtils.encryptPassword(newPassword);
        if (userService.resetUserPwd(userId, newPassword) > 0)
        {
            // 更新缓存用户密码&密码最后更新时间
            loginUser.getUser().setPwdUpdateDate(DateUtils.getNowDate());
            loginUser.getUser().setPassword(newPassword);
            tokenService.setLoginUser(loginUser);
            return success();
        }
        return error("修改密码异常，请联系管理员");
    }

    /**
     * 头像上传（走统一对象存储客户端，local 存储时存于 profile/upload 下保持前端展示兼容）
     */
    @Log(title = "用户头像", businessType = BusinessType.UPDATE)
    @PostMapping("/avatar")
    public AjaxResult avatar(@RequestParam("avatarfile") MultipartFile file) throws Exception
    {
        if (!file.isEmpty())
        {
            LoginUser loginUser = getLoginUser();
            // 图像格式校验
            FileUploadUtils.assertAllowed(file, MimeTypeUtils.IMAGE_EXTENSION);

            // 走统一存储客户端上传
            OssConfig config = OssFactory.getDefaultConfig();
            FileStorageClient client = OssFactory.getClient(config);
            String extension = FileUploadUtils.getExtension(file);
            String key = DateUtils.datePath() + "/" + IdUtils.fastSimpleUUID()
                    + (StringUtils.isNotEmpty(extension) ? "." + extension : "");
            try (InputStream in = file.getInputStream())
            {
                client.upload(config, key, in, file.getSize(), file.getContentType());
            }
            // local 存储 getPublicUrl 返回 null，回退为 /profile/upload/ 相对路径保持前端展示兼容
            URL publicUrl = client.getPublicUrl(config, key);
            String avatar = publicUrl != null ? publicUrl.toString() : Constants.RESOURCE_PREFIX + "/upload/" + key;

            if (userService.updateUserAvatar(loginUser.getUserId(), avatar))
            {
                deleteOldAvatar(loginUser.getUser().getAvatar());
                AjaxResult ajax = AjaxResult.success();
                ajax.put("imgUrl", avatar);
                // 更新缓存用户头像
                loginUser.getUser().setAvatar(avatar);
                tokenService.setLoginUser(loginUser);
                return ajax;
            }
        }
        return error("上传图片异常，请联系管理员");
    }

    /**
     * 删除旧头像文件（/profile/upload/ 前缀走本地存储客户端，/profile/avatar/ 旧格式走本地删除，异常忽略）
     */
    private void deleteOldAvatar(String oldAvatar)
    {
        if (StringUtils.isEmpty(oldAvatar))
        {
            return;
        }
        try
        {
            String uploadPrefix = Constants.RESOURCE_PREFIX + "/upload/";
            String avatarPrefix = Constants.RESOURCE_PREFIX + "/avatar/";
            if (oldAvatar.startsWith(uploadPrefix))
            {
                OssConfig config = OssFactory.getConfig("local");
                OssFactory.getClient(config).delete(config, oldAvatar.substring(uploadPrefix.length()));
            }
            else if (oldAvatar.startsWith(avatarPrefix))
            {
                FileUtils.deleteFile(QiluoConfig.getProfile() + oldAvatar.substring(Constants.RESOURCE_PREFIX.length()));
            }
        }
        catch (Exception ignored)
        {
            // 旧头像清理失败不影响主流程
        }
    }
}
