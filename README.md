# Hệ thống Chat, Truyền File và Gọi Thoại P2P Lai (Java Maven)

Dự án Maven đa module triển khai mô hình **P2P lai (Hybrid P2P)** kết hợp **TCP**, **UDP**, **HTTP** và **Java RMI**.

## 1. Cấu trúc Module
- `common`: Model, hằng số giao thức, `FrameCodec` (`4-byte big-endian length + 1-byte type + payload`), `SecurityUtil` (`PBKDF2WithHmacSHA256` + salt, `SHA-256`), `NetworkUtil` (dò IP LAN), interface RMI `AdminRmiService`.
- `server`: HTTP Server (`8080`), TCP Control Server (`8888`), UDP Heartbeat (`9999`), Java RMI Registry (`1099`) & Export (`1100`), lưu trữ JSON đồng bộ bằng `ReentrantReadWriteLock` trong `data/`.
- `admin`: Ứng dụng quản trị kết nối Server qua Java RMI (FlatLaf Light/Dark, KPI dashboard, bảng user online, Kick User).
- `client`: Ứng dụng người dùng cuối P2P (Chat 1-1 & nhóm, quét LAN UDP `9998`, typing UDP, truyền file chunk `64KB` bằng `RandomAccessFile` hỗ trợ Pause/Resume/SHA-256, gọi thoại UDP PCM `16kHz/20ms`, Benchmark TCP vs UDP & P2P Lai vs Client-Server).

## 2. Yêu cầu môi trường
- **JDK 17+** (khuyến nghị JDK 17 hoặc 21/23)
- **Apache Maven 3.8+**

## 3. Lệnh biên dịch & kiểm thử
```bash
mvn clean package
```
Để cài đặt module `common` vào local Maven repository trước khi chạy độc lập từng module bằng `mvn -pl <module> exec:java`:
```bash
mvn clean install
```

## 4. Hướng dẫn chạy từng module

### A. Chạy trên cùng 1 máy (Multi-instance)
1. **Khởi động Server** (Terminal 1):
   ```bash
   mvn -pl server exec:java
   ```
   Ghi lại địa chỉ **LAN IP** mà Server in ra màn hình console (ví dụ `192.168.1.10`).

2. **Khởi động Admin** (Terminal 2 - tùy chọn):
   ```bash
   mvn -pl admin exec:java
   ```
   - Nhập **IP Server** vừa thấy ở bước 1 -> bấm **Kiểm tra kết nối**.
   - Đăng nhập mặc định: `admin` / `admin123`.

3. **Khởi động nhiều Client** (Terminal 3, Terminal 4...):
   ```bash
   mvn -pl client exec:java
   ```
   - Nhập **IP Server** -> bấm **Kiểm tra kết nối**.
   - Đăng ký 2 tài khoản (ví dụ `alice` và `bob`) rồi đăng nhập trên từng cửa sổ.

### B. Chạy qua mạng LAN (Nhiều máy)
1. Trên máy chủ: chạy `mvn -pl server exec:java`. Đảm bảo Firewall cho phép các cổng `8080/TCP`, `8888/TCP`, `9999/UDP`, `1099/TCP`, `1100/TCP`.
2. Trên các máy khách: chạy `mvn -pl client exec:java` hoặc `mvn -pl admin exec:java`, nhập **IP LAN** của máy chủ (được tự động lưu vào `client-config.properties` / `admin-config.properties`). Mở cổng P2P `9000-9950/TCP` và `9998/UDP` nếu bật Firewall.

## 5. Kịch bản Test Demo
1. **Đăng ký & Đăng nhập HTTP (`8080`):** Kiểm tra kết nối, đăng ký 2 user, đăng nhập nhận `sessionToken`.
2. **Quét LAN UDP (`9998`) & Chat 1-1 P2P (`9000+`):** Bấm `Quét LAN`, chọn bạn bè, gõ tin nhắn kiểm tra trạng thái `"Đang gõ..."` qua UDP và bong bóng chat qua TCP Peer.
3. **Chat Nhóm:** Tạo nhóm ở Client 1, chọn nhóm & bấm `Tham gia nhóm` ở Client 2, gửi tin nhắn nhóm (Server trả danh sách thành viên, máy gửi truyền thẳng P2P tới từng peer).
4. **Truyền File lớn (`64KB`) + Pause/Resume + SHA-256:** Gửi file > 50MB, bấm `Tạm dừng` giữa chừng rồi `Tiếp tục` (hoặc ngắt kết nối tạm thời) để kiểm tra nối lại từ `fileId + offset` và badge `SHA-256 Hợp lệ ✓`.
5. **Gọi thoại UDP (`PCM 16kHz, 20ms`):** Bấm `Gọi thoại`, chấp nhận cuộc gọi, kiểm tra đồng hồ `mm:ss` và nút `Tắt/Bật Mic`.
6. **Admin RMI (`1099/1100`):** Xem KPI & danh sách online, chọn user và bấm `Kick User` để xác minh user bị ngắt kết nối ngay lập tức.
7. **Benchmark thực nghiệm:** Bấm `Benchmark TCP/UDP` để đo thực tế RTT, Jitter, tỉ lệ mất gói, tốc độ truyền `MB/s` và xuất bảng so sánh Markdown/CSV.
