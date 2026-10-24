package com.qiluo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 启动程序
 *
 * @author qiluo
 */
@SpringBootApplication
@EnableScheduling
public class QiluoApplication
{
    private static final Logger log = LoggerFactory.getLogger(QiluoApplication.class);

    /** 启动成功猫脸横幅（文本块内反斜杠已转义，行宽 <=60） */
    private static final String SUCCESS_BANNER = """
            *  .  *     .  *
               /\\/\\
              ( o.o )   QiLuo 启动成功
             =(  _~_  )=  ~ 服务就绪，喵 ~
            """;

    public static void main(String[] args)
    {
        // System.setProperty("spring.devtools.restart.enabled", "false");
        SpringApplication.run(QiluoApplication.class, args);
        log.info("\n{}", SUCCESS_BANNER);
    }
}
