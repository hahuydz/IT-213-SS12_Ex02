# Bài 2: Dò Lỗi & Tối Ưu Cấu Hình — Xử Lý Bẫy Ô Nhiễm Standard Output (Stdio Pollution)

**Chủ đề:** MCP Server (Spring Boot) chạy qua Stdio Transport bị lỗi do banner/log in ra System.out
**Lỗi gặp phải:**
```
[Error] Failed to parse JSON-RPC message from MCP Server.
Unexpected token '  .   ____          _            __ _ _', line 1, column 3.
Connection terminated unexpectedly.
```

---

## 1. Phân tích nguyên nhân kỹ thuật

### 1.1 Cơ chế hoạt động của Stdio Transport
- Với **Stdio Transport**, MCP Client (Claude Desktop) khởi động tiến trình MCP Server như một tiến trình con và giao tiếp qua 2 luồng chuẩn của hệ điều hành:
  - **stdin**: Client gửi message **JSON-RPC request** xuống Server.
  - **stdout**: Server gửi message **JSON-RPC response/notification** ngược lên Client.
- Giao thức MCP yêu cầu **stdout phải là một kênh thuần khiết** chỉ chứa các message JSON-RPC được phân tách bởi newline — không được lẫn bất kỳ ký tự nào khác.

### 1.2 Vì sao banner/log in ra System.out làm tê liệt giao thức
- Spring Boot mặc định in **Banner ASCII** (bắt đầu bằng chuỗi `  .   ____          _            __ _ _` chính là banner mùa xuân) và toàn bộ log của **Logback** ra `System.out`.
- `System.out` trong Java chính là luồng **stdout** của tiến trình — đúng luồng mà MCP Client đang lắng nghe để đọc JSON-RPC.
- Kết quả: stdout bị **ô nhiễm (polluted)** với văn bản không phải JSON-RPC. Client cố parse dòng đầu tiên `  .   ____ ...` bằng JSON parser → ném lỗi `Unexpected token` → không nhận được bất kỳ phản hồi hợp lệ nào → **Connection terminated unexpectedly**.
- Đây là **lỗi nghiêm trọng mang tính "tê liệt hoàn toàn"**: chỉ cần 1 ký tự lạ trên stdout là toàn bộ phiên làm việc JSON-RPC vỡ vụn, dù phần logic server có chạy đúng tuyệt đối.

### 1.3 Vì sao System.err an toàn
- Hệ điều hành cung cấp **2 luồng đầu ra riêng biệt**: `stdout` (1) và `stderr` (2).
- MCP Client **chỉ đọc stdout** để nhận JSON-RPC, còn **stderr được bỏ qua / ghi vào file log riêng** của Client.
- Do đó: ghi log vào stderr = vừa theo dõi được log hệ thống, vừa **không bao giờ làm hỏng** luồng truyền tin JSON-RPC.

---

## 2. Bản vá mã nguồn Java

**File:** `src/main/java/com/rikkei/mcp/LogisticsMcpServerApplication.java`

```java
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
```

### Giải thích bản vá
- `new SpringApplication(...)` thay vì gọi tĩnh `SpringApplication.run(...)` cho phép **cấu hình trước khi khởi động**.
- `app.setBannerMode(Banner.Mode.OFF)` → **tắt hoàn toàn banner ASCII** của Spring Boot, không còn bất kỳ ký tự nào được in ra stdout khi khởi động.
- Banner cũng có thể tắt qua `application.properties`: `spring.main.banner-mode=off`.

---

## 3. Bản vá cấu hình Logback

**File:** `src/main/resources/logback-spring.xml`

```xml
<?xml version="1.0" encoding="UTF-8"?>
<configuration>

    <!--
        Appender ConsoleAppender với target = System.err
        => Toàn bộ log (INFO/DEBUG/ERROR) được ghi ra luồng Standard Error (stderr),
           KHÔNG bao giờ chạm vào luồng Standard Output (stdout) — nơi MCP Client
           đọc các message JSON-RPC.
    -->
    <appender name="STDERR" class="ch.qos.logback.core.ConsoleAppender">
        <target>System.err</target>
        <encoder>
            <pattern>%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{36} - %msg%n</pattern>
        </encoder>
    </appender>

    <!-- Root logger: bắt toàn bộ log mọi mức độ, chuyển hết sang STDERR -->
    <root level="INFO">
        <appender-ref ref="STDERR"/>
    </root>

</configuration>
```

### Giải thích cấu hình
- `<target>System.err</target>` — điểm mấu chốt: `ConsoleAppender` mặc định ghi vào `System.out`; đổi target sang `System.err` sẽ **chuyển hướng toàn bộ log** sang luồng stderr.
- Root logger với `<appender-ref ref="STDERR"/>` đảm bảo **mọi mức độ log (INFO, DEBUG, ERROR)** từ tất cả các package đều đi qua appender này.
- Đặt tên đúng `logback-spring.xml` (thay vì `logback.xml`) để Spring Boot tự động nạp với profile support; nếu dùng `logback.xml`, Spring Boot cũng vẫn nạp nhưng không hỗ trợ `<springProfile>`.

---

## 4. Giải thích cơ chế — Vì sao chuyển log sang System.err vẫn theo dõi được mà không phá vỡ JSON-RPC

| Luồng | Vai trò trong Stdio MCP | Nội dung |
|---|---|---|
| **stdout (System.out)** | Kênh truyền tin chính | Chỉ chứa message JSON-RPC (request/response) |
| **stderr (System.err)** | Kênh chẩn đoán (diagnostic) | Chứa banner (nếu bật), log INFO/DEBUG/ERROR, stack trace |

1. **Hệ điều hành tách biệt 2 luồng đầu ra**: stdout và stderr là 2 pipe vật lý riêng biệt. Khi Client (Claude Desktop) spawn tiến trình Server, nó có thể redirect stderr về console/terminal hoặc file log riêng.
2. **MCP Client chỉ parse dữ liệu từ stdout** — stderr không bao giờ được đọc như dữ liệu JSON-RPC, nên log nằm ở stderr **không thể làm biến dạng giao thức**.
3. **Lập trình viên vẫn theo dõi được đầy đủ log**: khi chạy Server thủ công trong terminal, `2>&1` hoặc mặc định terminal hiển thị cả 2 luồng → vẫn thấy đủ INFO/DEBUG/ERROR; khi chạy qua Claude Desktop, stderr được ghi vào log của Client → vẫn truy vết được lỗi (ví dụ xem log output của tiến trình Server trong Claude Desktop / CLI).
4. **Tóm lại**: stdout = "đường ống dữ liệu sạch", stderr = "bảng điều khiển chẩn đoán". Tách log khỏi stdout giúp vừa giữ giao thức JSON-RPC nguyên vẹn, vừa không mất khả năng giám sát hệ thống.

---

## 5. Tóm tắt các bước sửa lỗi hoàn chỉnh

1. Tắt Banner: `app.setBannerMode(Banner.Mode.OFF)` trong `main()`.
2. Chuyển toàn bộ log sang stderr bằng `logback-spring.xml` với `<target>System.err</target>`.
3. (Tùy chọn) Trong `application.properties`: `spring.main.banner-mode=off`.
4. Khởi động lại Server → stdout chỉ còn các dòng JSON-RPC → Claude Desktop kết nối thành công.
