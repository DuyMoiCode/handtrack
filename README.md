# Hand Track

![icon](docs/icon.png)

**Điều khiển điện thoại bằng bàn tay qua camera trước — chạy hoàn toàn trên máy, không gửi ảnh đi đâu.**

App Android theo dõi bàn tay bằng MediaPipe (21 khớp), vẽ khung xương lên camera, cho phép gắp–kéo
thẻ ảnh/video (AR), đánh chữ Morse bằng ngón tay (có Telex tiếng Việt) và hiện số đo hiệu năng thật
(FPS, độ trễ suy luận).

> Không quảng cáo, không tài khoản, không máy chủ. App **không xin quyền Internet** — quyền
> `INTERNET` bị gỡ hẳn trong manifest nên về mặt kỹ thuật app không thể gửi dữ liệu ra ngoài.

## Tính năng

- **Theo dõi bàn tay 21 khớp** theo thời gian thực, có làm mượt và chống khớp "nhảy cóc".
- **Khung xương phát sáng** khớp đúng vị trí tay, hỗ trợ màn dọc và màn ngang.
- **Thẻ AR**: tối đa 4 thẻ ảnh/video 9:16, gắp và kéo bằng chạm ngón cái–ngón trỏ; mặc định không có thẻ.
- **Đánh chữ Morse**: ngón cái chạm ngón trỏ/middle/áp út/út để nhập chấm, gạch, cách, xoá; bảng 36
  ký tự (A–Z, 0–9), ký tự không khả thi tự làm tối; **gõ tiếng Việt kiểu Telex** (`aa`=â, `aw`=ă,
  `as`=á, `dd`=đ…).
- **Hiệu ứng trái tim** khi hai đầu ngón trỏ của hai tay chạm nhau.
- **Số đo thật** trên màn hình: FPS camera/AI, thời gian suy luận, độ trễ đầu–cuối, RAM/CPU/nhiệt.

## Yêu cầu

- Android 8.0 (API 26) trở lên, **arm64-v8a**.
- Camera trước hoạt động tốt trong điều kiện đủ sáng.

## Cài đặt

1. Vào mục **[Releases](../../releases)** của repo, tải file `HandTrack-v*.apk` mới nhất.
2. Mở file vừa tải → cho phép "Cài từ nguồn không xác định" nếu máy hỏi.
3. Mở app → cấp quyền **Camera**. Xong, không cần bước nào khác.

## Cách dùng

1. Đưa bàn tay trước camera, cách 30–60 cm, lòng bàn tay hướng về camera, đủ sáng.
2. Khung xương hiện lên = app đang thấy tay. Không thấy thì đổi khoảng cách/ánh sáng.
3. **Thẻ ảnh/video**: mở ⚙ → *Khung AR* → *Thêm thẻ* → chọn ảnh hoặc video. Chạm vào thẻ để đổi
   nội dung; chạm 1/3 dưới thẻ rồi gắp bằng ngón cái–trỏ để kéo.
4. **Morse**: chạm ngón cái vào từng đầu ngón để đánh; thanh chữ ở đáy hiện chữ đã đánh và mã đang
   đánh. Ví dụ `A` (`.−`) rồi `A` nữa = **Â**, thêm `S` (`...`) = **Ấ**.
5. **Trái tim**: giơ hai tay, chạm hai đầu ngón trỏ vào nhau.
6. ⚙ để chỉnh: Engine (CPU/GPU), cỡ ảnh AI, cỡ camera, chiều khung xương, ngưỡng chạm, Telex,
   đổi camera trước/sau.

## Cài đặt trong app (⚙)

- **Số bàn tay**: 1 (nhẹ máy) hoặc 2 (cần cho hiệu ứng trái tim hai ngón trỏ).
- **Gương hình (camera trước)**: bật cho máy hiển thị như soi gương; **tắt** cho máy hiển thị
  không gương (một số Sony Xperia).
- **Lật khung xương**: chỉnh nếu khung xương ngược phía so với hình trên máy lạ.
- **Chiều khung xương**: xoay 0/90/180/270° cho ROM xử lý ảnh khác thường.
- **Kích thước phân tích AI / quyền tin cậy / CPU–GPU / kích thước preview**: máy yếu nên hạ cỡ
  phân tích và dùng CPU; số đo thật hiện ngay trên màn hình để tự đánh giá.

## Quyền riêng tư

- Chỉ dùng quyền **CAMERA**. Không có quyền Internet, không đọc bộ nhớ ngoài (ảnh/video chọn qua
  hộp chọn tệp của hệ thống, app chỉ giữ đường dẫn).
- Toàn bộ xử lý AI chạy trên máy bằng model đóng trong APK.

## Tự build

Yêu cầu: JDK 17+, Android SDK 35, Gradle 8.9.

```bash
./gradlew testDebugUnitTest     # 195 unit test
./gradlew assembleRelease       # APK ở app/build/outputs/apk/release/
```

Không có `keystore.properties` thì bản release được ký bằng khoá **debug** (vẫn cài thử được).

## Thư viện dùng trong app

| Thư viện | Dùng cho | Giấy phép |
|---|---|---|
| `com.google.mediapipe:tasks-vision` | Hand Landmarker 21 khớp | Apache-2.0 |
| `androidx.camera` (core, camera2, lifecycle, view) | CameraX preview + phân tích khung | Apache-2.0 |
| `androidx.compose` (ui, material3, icons) | Giao diện | Apache-2.0 |
| `kotlin-stdlib`, `kotlinx-coroutines` | Ngôn ngữ + luồng | Apache-2.0 |

Model `app/src/main/assets/hand_landmarker.task` lấy từ MediaPipe Hand Landmarker (Apache-2.0).

## Giấy phép

Xem [LICENSE](LICENSE): mã nguồn **chỉ để xem và tải về dùng cá nhân**. Không được sửa đổi, đổi tên
hay phát hành lại khi chưa có sự đồng ý của tác giả.
