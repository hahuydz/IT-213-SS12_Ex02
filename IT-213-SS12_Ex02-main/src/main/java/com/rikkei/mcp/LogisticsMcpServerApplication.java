package com.rikkei.mcp;

import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class LogisticsMcpServerApplication {
    public static void main(String[] args) {
        // Cách 1: Dùng SpringApplicationBuilder (khuyến nghị)
        // new SpringApplicationBuilder(LogisticsMcpServerApplication.class)
        //         .bannerMode(Banner.Mode.OFF)
        //         .run(args);

        // Cách 2: Tạo đối tượng SpringApplication và tắt Banner
        SpringApplication app = new SpringApplication(LogisticsMcpServerApplication.class);
        // LỖI CŨ: SpringApplication.run(...) mặc định in banner ASCII ra System.out
        // FIX: Tắt hoàn toàn Banner khởi động qua Banner.Mode.OFF
        app.setBannerMode(Banner.Mode.OFF);
        app.run(args);
    }
}
