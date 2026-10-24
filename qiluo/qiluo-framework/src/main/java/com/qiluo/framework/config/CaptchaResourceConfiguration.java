package com.qiluo.framework.config;

import java.util.List;

import cloud.tianai.captcha.application.ImageCaptchaApplication;
import cloud.tianai.captcha.common.constant.CaptchaTypeConstant;
import cloud.tianai.captcha.resource.common.model.dto.Resource;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 验证码自定义背景图资源注册
 * 将 qiluo-admin 的 resources/captcha/bg/*.jpg 批量注册为全部图片类验证码的背景资源
 * （SLIDER/ROTATE/CONCAT/WORD_IMAGE_CLICK 共用同一组背景图；滑块与旋转模板由 tianai 内置
 * 资源提供，文字点选字体见 application.yml 的 captcha.font-path）
 *
 * @author qiluo
 */
@Component
public class CaptchaResourceConfiguration
{
    private static final Logger log = LoggerFactory.getLogger(CaptchaResourceConfiguration.class);

    /** 背景图适用的验证码类型（tianai-captcha 1.5.2 全部图片类验证码） */
    private static final List<String> CAPTCHA_TYPES = List.of(
            CaptchaTypeConstant.SLIDER,
            CaptchaTypeConstant.ROTATE,
            CaptchaTypeConstant.CONCAT,
            CaptchaTypeConstant.WORD_IMAGE_CLICK);

    /** 背景图资源路径（classpath） */
    private static final String[] BACKGROUND_PATHS = {
        "captcha/bg/bg1.jpg",
        "captcha/bg/bg2.jpg",
        "captcha/bg/bg3.jpg",
        "captcha/bg/bg4.jpg",
        "captcha/bg/bg5.jpg",
        "captcha/bg/bg6.jpg"
    };

    private final ImageCaptchaApplication imageCaptchaApplication;

    public CaptchaResourceConfiguration(ImageCaptchaApplication imageCaptchaApplication)
    {
        this.imageCaptchaApplication = imageCaptchaApplication;
    }

    /**
     * 注册自定义背景图（tianai 内置默认资源仅含滑块/旋转模板，不含背景图；
     * 未注册背景图的类型生成时会抛“store中资源为空”）
     */
    @PostConstruct
    public void registerCaptchaResources()
    {
        for (String type : CAPTCHA_TYPES)
        {
            for (String path : BACKGROUND_PATHS)
            {
                imageCaptchaApplication.getImageCaptchaResourceManager().getResourceStore()
                        .addResource(type, new Resource("classpath", path));
            }
        }
        // 启动验证点：注册组合数应与 captcha/bg 清单一致
        log.info("验证码背景图注册完成: {} 张 × {} 类型", BACKGROUND_PATHS.length, CAPTCHA_TYPES.size());
    }
}
