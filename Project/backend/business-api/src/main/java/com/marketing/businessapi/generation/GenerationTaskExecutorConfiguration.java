/*
 * 文件职责：Spring 配置类，定义文案生成任务的线程池。
 * 主要内容：创建核心/最大线程数均为 4、队列容量 20、采用 AbortPolicy 拒绝策略的 ThreadPoolExecutor Bean，应用关闭时自动 shutdown。
 */
package com.marketing.businessapi.generation;

import com.marketing.businessapi.workspace.Workspace;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Configuration
public class GenerationTaskExecutorConfiguration {
    @Bean(destroyMethod = "shutdown")
    public ThreadPoolExecutor generationTaskExecutor() {
        return new ThreadPoolExecutor(
                4, 4, 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(20),
                new ThreadPoolExecutor.AbortPolicy()) {
            @Override public void execute(Runnable command) { super.execute(Workspace.capture(command)); }
        };
    }
}
