# HandTrack — báo cáo kỹ thuật

**Gói:** `vn.duymoicode.handtrack` · **Bản hiện tại:** 0.1.4 (build 5) · **APK:** 30,1 MB
**Nền tảng:** Kotlin · Jetpack Compose · CameraX · MediaPipe Hand Landmarker (Tasks Vision)
**Bảo mật:** chỉ quyền `CAMERA` — không INTERNET, không gửi ảnh đi đâu. Model nằm trong APK.

---

## 1. App làm gì

Nhận diện bàn tay realtime bằng camera trước, vẽ khung xương 21 khớp và 5 marker màu ở đầu ngón
(Thumb đỏ · Index cyan · Middle vàng · Ring tím · Pinky hồng), tối đa 2 bàn tay, hiện số tay /
Left-Right / FPS / độ trễ / RAM. Bảng điều khiển ngay trên màn hình: FPS trần, cỡ AI, cỡ camera,
Engine GPU/CPU, Gương, số bàn tay.

## 2. Kiến trúc

| Lớp | Việc |
|---|---|
| `MainActivity` | Xếp 3 lớp: PreviewView → HandOverlayView → ComposeView; điều phối toàn bộ |
| `CameraManager` | CameraX, `STRATEGY_KEEP_ONLY_LATEST`, RGBA_8888, `MIRROR_MODE_OFF` |
| `FrameConverter` | Xoay + thu nhỏ trong **một** lần vẽ, tái dùng Bitmap/Paint (0 cấp phát mỗi khung) |
| `FrameTransform` | Toán xoay/scale thuần → test được trên JVM |
| `HandLandmarkerManager` | MediaPipe LIVE_STREAM, **pipeline 2 khe**, GPU→CPU fallback, đóng model an toàn |
| `HandTrackingProcessor` | Lọc One Euro, chuẩn hoá Left/Right, đo FPS/độ trễ — không phụ thuộc Android |
| `HandSkeletonRenderer` / `FingerTipRenderer` | Quang 3 lớp nét + marker; Path/Paint dùng lại |
| `HandOverlayView` | View thuần, `invalidate` mỗi khung — không recomposition |
| `ViewMapper` | Quy đổi toạ độ khớp đúng `FILL_CENTER`, thuần toán học |
| `DisplaySettings` | SharedPreferences: FPS, cỡ AI, cỡ camera, engine, gương, số tay |
| `CrashGuard` | Ghi lỗi vào `filesDir`, lần sau hiện thẻ đỏ có nút Sao chép/Gửi |

**Nguyên tắc:** phần toán và phần quyết định (xoay, scale, lật, lọc, handedness) tách khỏi Android
để test được trên JVM; phần Android chỉ còn là I/O.

## 3. Lỗi đã tìm ra và sửa

| # | Lỗi | Nguyên nhân thật | Sửa |
|---|---|---|---|
| 1 | Nhãn Left/Right | Tài liệu cũ nói phải đảo nhãn | Đo bằng chính model: ảnh chưa lật → nhãn đúng, **không đảo** |
| 2 | Cam trước bị ngược tay | HyperOS không lật preview dù đặt cam trước, overlay vẫn lật → lệch một lần lật | `MIRROR_MODE_OFF` + lật phần mềm **cả hai lớp** theo một cờ duy nhất |
| 3 | Không đổi được cỡ AI | CameraX không có 640×360 / 960×540 cho 16:9 → mọi lựa chọn rơi về 1280×720 | Thu nhỏ **trong app**, áp dụng ngay, không rebind camera |
| 4 | **Crash khi đưa tay vào cam** | Cỡ ảnh dùng để vẽ chưa bao giờ được gán → 0. Không có tay thì không vẽ nên không sao; có tay → tính toạ độ với cỡ 0 → `IllegalArgumentException` trong `onDraw` → chết app | Lấy cỡ ảnh từ chính bitmap đưa vào model; overlay bỏ qua khung chưa có cỡ; thêm test hồi quy |
| 5 | Rủi ro crash native | Đóng model khi còn khung đang xử lý (SIGSEGV, không stacktrace) | `retire()`: chờ hết khung đang bay rồi mới đóng (tối đa 3 s) |

## 4. Hiệu năng

**Số đo trên máy thật (Xiaomi 15, Snapdragon 8 Elite):**

| Cấu hình | FPS |
|---|---|
| AI 1280×720 | 13–14 |
| AI 640×360 | 14–15 |

Giảm 4 lần dữ liệu ảnh mà FPS gần như không đổi ⇒ **nút thắt không phải ảnh** mà là nhịp pipeline:
bản cũ chỉ gửi khung khi model rảnh, nên mỗi vòng = 48 ms suy luận **+ tới 33 ms chờ khung camera
kế tiếp** ≈ 80 ms → ~13 FPS.

**Đã sửa:** pipeline 2 khe — trong lúc model chạy, khung kế tiếp đã được xoay + thu nhỏ sẵn; model
xong là gửi luôn. Chu kỳ còn ≈ thời gian suy luận ⇒ kỳ vọng **~20 FPS**; đổi lại chậm thêm ~1 khung.

**Đòn bẩy còn lại:** `numHands = 1` (bớt nửa chi phí landmark khi 2 tay trong khung), Engine CPU nếu
GPU không thực sự chạy trên ROM này, hạ camera preview xuống 1280×720 để bớt nhiệt.

**Đo trên màn hình:** `Cam … · AI … · chuyển … ms · suy luận … ms · RAM … MB` — đọc là biết nghẽn ở đâu:
`Cam` thấp ⇒ nghẽn camera; `suy luận` tăng dần ⇒ máy bị bóp xung vì nóng.

## 5. Kiểm chứng

- **48/48 unit test PASS** (gồm test render thật bằng Skia: đúng màu, đúng vị trí từng marker,
  đúng chiều lật; test hồi quy cho crash cỡ ảnh 0).
- Toạ độ landmark đối chiếu bằng chính `hand_landmarker.task` chạy trên ảnh bàn tay thật, rồi dựng
  lại khung hình điện thoại để so bằng mắt.
- `aapt2 dump permissions` chỉ còn `CAMERA`.
- APK sau khi upload đã tải lại và so SHA-256: khớp byte.

## 6. Còn mở

- Chưa xác nhận GPU delegate có thực chạy trên máy (cần so `suy luận` giữa Engine GPU và CPU).
- Trần ~20 FPS của model; muốn mượt hơn nữa phải **nội suy khung hình** (tăng độ mượt cảm nhận,
  không tăng số lần nhận diện).
- Chưa test trên thiết bị thứ hai (máy khác có thể lật preview khác).
