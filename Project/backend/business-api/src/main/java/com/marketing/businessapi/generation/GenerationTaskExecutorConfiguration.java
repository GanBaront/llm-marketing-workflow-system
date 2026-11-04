package com.marketing.businessapi.generation;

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
                new ThreadPoolExecutor.AbortPolicy());
    }
}
