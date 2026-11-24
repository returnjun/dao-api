package daoha.top;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Configurable;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
/**
 * 应用启动入口。
 * MapperScan 扫描 infrastructure 层 DAO 包，注册 MyBatis 映射接口
 * （含新增的渠道多 Key 池、语义缓存、Prompt 模板 DAO）。
 *
 * @author daohaha
 */

@SpringBootApplication
@Configurable
// 开启 Spring 定时任务调度，驱动渠道主动健康探测（ChannelProbeScheduler）等 @Scheduled 方法
@EnableScheduling
@MapperScan("daoha.top.infrastructure.dao")
public class Application {

    public static void main(String[] args){
        // 必须透传 args，否则所有命令行参数（--server.port、--spring.profiles.active 等）全部失效，
        // 端口等配置只能依赖 jar 内 yml，且会被环境变量（如 SERVER_PORT）抢占
        SpringApplication.run(Application.class, args);
    }

}
