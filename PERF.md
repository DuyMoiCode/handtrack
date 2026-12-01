# HandTrack — báo cáo tối ưu hiệu năng

**Bản:** 0.1.5 (build 6) · `vn.duymoicode.handtrack` · APK 30,2 MB · 59/59 unit test PASS
**Máy đích:** Xiaomi 15 · Snapdragon 8 Elite · 12 GB
**Nguyên tắc:** không tuyên bố cải thiện khi chưa đo trên máy thật. Mọi số dưới đây ghi rõ **đo ở đâu**.

---

## 0. Tóm tắt

| Hạng mục | Kết quả |
|---|---|
| Lỗi logic tìm được | **Pipeline 2 khe bị vô hiệu** bởi một lệnh kiểm tra `isBusy` trong callback camera (chi tiết §3) |
| Đo trên VPS (CPU, model thật) | Độ phân giải ảnh, số bàn tay, ngưỡng tin cậy **gần như không đổi thời gian suy luận** (§2) |
| Backend mặc định mới | **CPU** (lý do ở §4) — vẫn đổi được bằng chip Engine, có ghi chú trung thực về backend |
| Số đo trên máy | Đã thêm 10 chỉ số + trung bình 5 s / 30 s, ba loại FPS tách riêng, log 1 dòng/giây gửi bằng 1 nút |
| Chưa làm được ở đây | 10 phút test nhiệt và FPS thật của bản mới — cần chạy trên máy bạn (§7) |

---

## 1. Baseline (số đo máy thật của bạn, bản 0.1.4)

| Cấu hình | FPS | Suy luận |
|---|---|---|
| AI 1280×720 | 13–14 | ~48 ms |
| AI 640×360 | 14–15 | ~48 ms |

Suy ra ngay: **giảm 4 lần dữ liệu ảnh mà FPS không đổi** ⇒ ảnh không phải nút thắt.

## 2. Đo thật trên VPS: ba giả thuyết phổ biến đều SAI

Chạy chính file `hand_landmarker.task` trong APK bằng MediaPipe Python (XNNPACK CPU),
mỗi cấu hình 12 lần, lấy trung vị:

**Ảnh hưởng của độ phân giải ảnh đầu vào** (1 tay, conf 0.5)

| Ảnh vào | Ảnh A | Ảnh B |
|---|---|---|
| 640×360 | 25,7 ms | 25,3 ms |
| 960×540 | 25,0 ms | 26,2 ms |
| 1280×720 | 27,1 ms | 25,8 ms |

→ chênh lệch < 8 %, nằm trong sai số. MediaPipe **tự thu ảnh về 224×224** bên trong nên cỡ ảnh
vào hầu như không ảnh hưởng thời gian model. **Đây là lý do thật khiến “để 360p” không nhanh hơn.**

**Ảnh hưởng của số bàn tay** (chỉ 1 tay trong khung): 1 tay 26,6 / 23,8 ms · 2 tay 24,4 / 24,8 ms
→ **không khác biệt**. `numHands=1` chỉ giúp khi thật sự có 2 tay trong khung.

**Ảnh hưởng của ngưỡng tin cậy** 0.4 / 0.5 / 0.6: 25,3 / 29,8 / 24,9 ms và 25,6 / 24,3 / 23,9 ms
→ nhiễu, **không có quan hệ với tốc độ**. Hạ conf không làm nhanh hơn, chỉ làm nhận nhầm nhiều hơn.

## 3. Nút thắt thật: nhịp pipeline (đã sửa)

Bản cũ: sau mỗi lần suy luận, app **chờ khung camera kế tiếp** rồi mới chuyển ảnh và gửi lại.
Chu kỳ = 48 ms suy luận + tới 33 ms chờ ≈ **80 ms → ~13 FPS** (khớp đúng số bạn đo).

Thêm vào đó, khi rà lại code phát hiện **lỗi logic làm pipeline 2 khe không bao giờ hoạt động**:

```
// MainActivity, bản 0.1.4
if (manager.isBusy) { watchDog(); return }   // isBusy = có khung đang chạy HOẶC đang chờ
```

`isBusy` đúng gần như **mọi lúc** (vì luôn có khung đang suy luận) ⇒ khung mới bị bỏ, khe chờ
không bao giờ được lấp ⇒ thực chất chỉ còn pipeline **1 khe**. Đã bỏ kiểm tra này: việc chọn khe
do `HandLandmarkerManager.submitFrame()` quyết (nó trả `false` khi **cả hai** khe bận).

**Kỳ vọng (phép tính, chưa phải số đo máy):**
- Giữ GPU 48 ms: chu kỳ ≈ 48 + chuyển ảnh (~4 ms) ≈ 52 ms → **~19 FPS**
- Nếu CPU nhanh hơn (xem §4): chu kỳ ≈ 25–30 ms → **30+ FPS**

## 4. Backend: GPU hay CPU

- Bản cũ: **xin** GPU, không có cách nào biết GPU có thật chạy hay lùi CPU.
- Thực tế 48 ms/khung trên Snapdragon 8 Elite là **quá chậm** cho phép tính thuần: cùng model,
  chế độ nhận diện **đầy đủ** (chạy cả bộ phát hiện lòng bàn tay + landmark, không có bước bám tay
  nào để tái dùng) chạy **25 ms** trên EPYC 2017 — một CPU chậm hơn 8 Elite rất nhiều.
  Chênh lệch này khớp với chi phí **upload ảnh + đồng bộ GL mỗi khung** của GPU delegate.
- Vì vậy bản 0.1.5 **mặc định CPU**, và ghi rõ backend thật:
  - `GPU dựng được` — tạo landmarker GPU không lỗi
  - `GPU lỗi → CPU (…)` — kèm lý do lỗi
  - `GPU chết lúc chạy → CPU (sau N lỗi)` — lùi giữa chừng
  - `CPU (chọn tay)`
- Đây vẫn là **giả thuyết có căn cứ, chưa phải kết luận**: chip **Engine** đổi qua lại, dòng
  `suy luận` trên màn hình là trọng tài. Máy nào CPU chậm hơn thì bấm lại GPU.

## 5. Chi tiết từng chặng — đo được trên màn hình và trong log

Mỗi giây một dòng log (gửi bằng nút **Gửi log**):

```
t=12.3 cam=30 ai=19 draw=19 drop=2 conv=3.8 inf=22.4/23.1 cb=25.0 e2e=61.2/64.0
hands=1 eng=CPU ram=380 cpu=210 sys=42 gpu=n/a temp=38.5 th=0 res=960x540 nh=1 conf=0.5
```

| Chỉ số | Nghĩa |
|---|---|
| `cam` | khung camera tới app /giây |
| `ai` | số lần model trả kết quả /giây (**FPS nhận diện thật**) |
| `draw` | số lần lớp khung xương vẽ lại /giây |
| `drop` | khung bị bỏ trong 1 giây gần nhất (cả 2 khe bận) |
| `conv` | xoay + thu nhỏ ảnh |
| `inf` | thời gian model (trung bình 5 s / 30 s) |
| `cb` | từ lúc gán mốc khung tới lúc nhận kết quả |
| `e2e` | **trễ đầu-cuối**: camera giao khung → vẽ xong (5 s / 30 s) |
| `cpu` / `sys` | %CPU của app (100 % = 1 nhân) / toàn máy |
| `gpu` | %GPU nếu ROM cho đọc `kgsl-3d0/gpubusy`, không thì `n/a` |
| `temp` / `th` | nhiệt độ pin / mức thermal của hệ thống (0 = mát, ≥3 = bắt đầu hạ xung) |

Ba loại FPS **tách riêng** theo đúng yêu cầu — trước đây một con số “FPS” bị hiểu lẫn giữa
khung camera và số lần nhận diện.

## 6. Những gì đã sửa trong pipeline

| Yêu cầu | Cách làm |
|---|---|
| Mỗi landmarker tối đa 1 suy luận | `tryDispatch()` thoát ngay nếu còn khe `inFlight` |
| Tối đa 1 khung chờ, luôn mới nhất | 2 khe; khung cũ bị bỏ, không hàng đợi |
| Bỏ khung quá cũ | `submitFrame` trả `false` khi cả 2 khe bận → khung bị bỏ, đếm vào `drop` |
| Không copy ảnh thừa | mỗi khung đúng **một** lần vẽ (xoay + thu nhỏ gộp) vào bitmap tái dùng |
| Không cấp phát lặp lại | Bitmap/Paint/Path/FloatArray dùng lại; `RollingStats` dùng mảng vòng cố định |
| Không chặn callback CameraX | chuyển ảnh xong trả về ngay; suy luận chạy ở luồng MediaPipe |
| Không đồng bộ với UI thread | số đo ghi bằng khoá riêng, UI chỉ đọc ảnh chụp 250 ms/lần |
| Preview độc lập với nhận diện | preview là use-case riêng (TextureView), không đi qua đường suy luận |
| Tắt phải chờ suy luận xong | `retire()` chờ hết khung đang bay (tối đa 3 s) rồi mới `close()` |

## 7. Việc còn lại — cần chạy trên máy bạn (10 phút)

1. Mở app, đưa **1 tay** vào khung, để yên.
2. Đọc sau ~20 s: `AI … FPS` và `suy luận … ms`.
3. Bấm chip **Engine** (CPU ↔ GPU), đợi 20 s, đọc lại. **Giữ cấu hình nhanh hơn.**
4. Chạy liên tục **≥10 phút**, đọc `AI`, `suy luận (30s)`, `pin`, `thermal` ở các mốc 0 / 2 / 5 / 10 phút.
5. Bấm **Gửi log** → chọn Telegram → gửi cho mình. Log có đủ mọi cột để mình dựng bảng so sánh.

Tiêu chí nghiệm thu sẽ đối chiếu: AI ≥ 20 FPS ổn định, `thermal` không tăng tới 3, `suy luận (30s)`
không tăng quá ~30 % so với lúc đầu, `drop` gần 0.

## 8. File thay đổi

**Mới**
- `vision/RollingStats.kt` — thống kê trượt 5 s / 30 s, mảng vòng, không cấp phát
- `vision/PerfMonitor.kt` — gom ba loại FPS + từng chặng + số khung rơi
- `debug/SysStats.kt` — CPU app, CPU máy, RAM (PSS), nhiệt pin, thermal, %GPU nếu đọc được
- `debug/PerfLog.kt` — log 1 dòng/giây trong máy, ghi theo lô, tự cắt bớt
- `app/src/test/.../PerfStatsTest.kt`, `SysStatsTest.kt` — 11 test mới

**Sửa**
- `MainActivity.kt` — **bỏ cổng `isBusy`** (lỗi chính), nối toàn bộ số đo, nút Gửi log, `Conf`, ticker 1 s
- `vision/HandLandmarkerManager.kt` — mốc bắt khung, `inferenceMs`/`delayMs`, `delegateNote` trung thực, `confidence`, `retire()`
- `vision/HandTrackingProcessor.kt`, `model/Hand.kt` — mang mốc bắt khung để tính trễ đầu-cuối
- `ui/HandOverlayView.kt` — đo thời gian vẽ + trễ đầu-cuối, không ném lỗi khi vẽ
- `ui/HandTrackScreen.kt` — 3 dòng số đo, ba hàng chip (Camera/AI · Engine/N tay/Conf · Gửi log)
- `data/DisplaySettings.kt` — `confidence`, mặc định **CPU**, mặc định **1 tay**

APK: `HandTrack-v0.1.5-build6.apk` · SHA-256 `75ca9b0280a18dd84276d73a3a4a511fd391c76cc6346fb8034e15093b62e318`
(đã tải lại từ link, khớp byte) · chỉ quyền `CAMERA`.

## 9. Nút thắt còn lại

| Nút thắt | Trạng thái |
|---|---|
| Chờ khung camera giữa hai lần suy luận | **Đã sửa** (§3) |
| Pipeline 2 khe bị vô hiệu bởi `isBusy` | **Đã sửa** |
| Thời gian model (~25–48 ms) | Còn; đo được bằng chip Engine, không giảm được bằng cờ cấu hình |
| Model nặng hơn (lite/int8) | Tasks API chỉ phát hành **một** file `hand_landmarker.task`; bản `lite`/`sparse` chỉ có ở Hand Solution cũ (khác API, khác cách nạp) ⇒ **không đổi runtime khi chưa có benchmark** (đúng yêu cầu §5) |
| Nhiệt | Cần 10 phút đo thật; hạ `Camera` xuống 1280×720 và giữ 1 tay là hai đòn bẩy giảm nhiệt |
| Trễ hiển thị | `e2e` sẽ cho biết thật; nếu > 100 ms mới cần nội suy khung hình (tăng độ mượt cảm nhận, **không** tăng số nhận diện) |
