# HandTrack — báo cáo: nâng độ chính xác phát hiện chạm ngón

**Bản:** 0.2.0 (build 10) · 96/96 unit test PASS · APK 30,2 MB · chỉ quyền `CAMERA`
**Nguyên tắc:** unit test **không** phải bằng chứng về độ chính xác thật. Báo cáo này tách rõ
"đã kiểm chứng bằng máy" và "phải đo trên tay người dùng".

---

## 1. Kiểm toán bản cũ (0.1.8) — tìm ra 7 nguyên nhân

| # | Vấn đề | Hệ quả |
|---|---|---|
| 1 | **AND cứng**: phải có cả `r2 < ngưỡng` **và** `r3 < ngưỡng` | một hệ toạ độ sai tạm thời (tay nghiêng, cổ tay khuất) ⇒ **mất lần chạm thật** |
| 2 | Ngược lại, khi model gán ngón cái vào trong lòng bàn tay thì **cả hai** hệ đều "nhỏ" | **báo chạm sai** (đúng ảnh người dùng gửi: 4 ô sáng khi ngón xoè) |
| 3 | Chuẩn hoá bằng **chiều dài lòng bàn tay (0 → 9)** | khớp 0 là khớp **kém ổn định nhất** khi cổ tay bị che → mọi tỉ lệ trôi theo |
| 4 | Chỉ dùng khoảng cách, **không dùng hình học ngón** | bàn tay xoay làm 2D co lại, ngón vẫn duỗi thẳng mà vẫn tính là chạm |
| 5 | Debounce theo **số khung** | cùng thao tác cho kết quả khác nhau khi FPS 20 vs 30 |
| 6 | Không có **độc quyền ngón** | một khung nhiễu làm nhảy từ ngón này sang ngón khác |
| 7 | Sự kiện rời phát ngay khi điểm tụt | một khung nhiễu tạo "rời" mà không có "chạm" bù ⇒ log/đếm sai |

### Lỗi tài liệu: "3D ra > 0,60" vs "vùng trễ 0,45–0,75"

Kiểm tra mã: logic cũ dùng **vào 0,45 / ra 0,60** cho 3D và **0,60 / 0,75** cho 2D. Còn dòng chẩn
đoán trên giao diện lại viết tay "0,45–0,75" — tức **ghép ngưỡng vào của 3D với ngưỡng ra của 2D**.
Sai ở tài liệu, không sai ở logic, nhưng người dùng đọc số sai thì không thể chỉnh đúng.

**Đã sửa tận gốc:** ngưỡng giờ nằm trong một đối tượng duy nhất ([FingerThresholds]) và chuỗi hiển
thị được **sinh ra từ chính các giá trị đang chạy** (`hysteresis`), có test khoá lại. Không còn chỗ
nào viết tay số ngưỡng.

---

## 2. Công thức mới

**Chuẩn hoá — bề rộng lòng bàn tay** (khớp 5 ↔ 17), có đường lùi:

```
S2D = |L5 − L17|            nếu ≤ 6 px → S2D = 1,39 · |L0 − L9|
S3D = |W5 − W17|            (cùng luật; 1,39 = tỉ lệ dài/rộng đo được, trung vị 10 ảnh thật)
```

Vì sao đổi: hai gốc ngón trỏ/út nằm cùng mặt phẳng lòng bàn tay nên ổn định hơn nhiều so với cổ tay.
Số đo 10 ảnh thật: `|L0−L9| / |L5−L17| = 1,14 … 1,56`.

**Khoảng cách & độ với**

```
r2 = |L4 − L(tip)| / S2D        r3 = |W4 − W(tip)| / S3D
reach = |L4 − L0| / S2D  (hoặc 3D nếu có)     → cửa chặn: reach < 1,25 ⇒ khoá toàn bộ
```
Ngưỡng 1,25 lấy từ đo thật: tay xoè cho `reach` nhỏ nhất **1,56**.

**Điểm tin cậy (fusion, thay cho AND)**

```
e2 = clamp((rFar − r2) / (rFar − rNear))      mặc định rNear 0,25 · rFar 0,95
e3 = clamp((rFar − r3) / (rFar − rNear))      (không có 3D ⇒ e3 = e2)
eg = ½·clamp((178° − góc DIP)/40°) + ½·clamp((172° − góc IP ngón cái)/40°)
es = clamp(1 − jitter / 0,10)                 jitter = dao động trung bình đầu ngón cái + đầu ngón đích
score = 0,35·e2 + 0,35·e3 + 0,20·eg + 0,10·es
score = 0  nếu min(r2, r3) > 1,3 · rFar       (chặn ảo giác rõ ràng)
```

Mốc 178°/172° lấy từ đo thật (ngón xoè: DIP 172–180°, IP ngón cái 155–177°). Hướng tương đối
giữa ngón cái và ngón đích **có tính** nhưng **không** đưa vào điểm — nó trùng thông tin với r3
nên thêm trọng số chỉ làm nhiễu; nó được hiển thị trong khối Debug.

**Máy trạng thái (theo thời gian thật, không theo khung)**

```
IDLE ──score ≥ approach──► APPROACHING ──score ≥ enter──► CANDIDATE ──giữ 40 ms──► TOUCHED
  ▲                             │                            │                        │
  └──────────score thấp──────── RELEASING ◄──score ≤ release──┴────────────────────────┘
                                        giữ 80 ms mới phát "rời"
```
- **Độc quyền**: đang TOUCHED một ngón thì ngón khác không thể lên TOUCHED.
- **Chống lặp**: sự kiện chạm chỉ ở cạnh lên CANDIDATE → TOUCHED.
- **Rời tách riêng**: phát khi RELEASING → IDLE (đã xác nhận), hoặc khi mất tay > 250 ms.
- **Mất landmark tạm thời**: < 250 ms giữ nguyên trạng thái, không phát rời oan.

---

## 3. Hiệu chỉnh cá nhân hoá (offline)

**Quy trình trong app:** chip **Hiệu chỉnh** → 5 tư thế, mỗi tư thế 0,5 s chuẩn bị + 2 s thu mẫu
(tổng ~12,5 s):

1. Xoè bàn tay (không chạm) → phân bố **âm**
2. Chạm ngón trỏ → phân bố **dương** của ngón trỏ
3. Chạm ngón giữa · 4. Chạm áp út · 5. Chạm út

Mỗi khung ghi **điểm tin cậy** của cả 4 ngón (không lưu ảnh, không lưu landmark thô).

**Thống kê bền vững** (trung vị / p05 / p95, không dùng trung bình để tránh đuôi nhiễu):

```
tách = p05(điểm lúc chạm) − p95(điểm lúc không chạm)
đạt  ⇔ tách ≥ 0,12                    (dưới mức này coi như KHÔNG hiệu chỉnh được)
enter   = clamp((p95_neg + p05_pos)/2, 0,30 … 0,92)
release = max(p95_neg + 0,02, enter − 0,20), đồng thời ≤ enter − 0,05
chất lượng = clamp((tách − 0,12) / 0,40) → 0…100 %
```

- **Không báo thành công giả**: nếu hai phân bố chồng nhau, ngón đó bị đánh `accepted = false`,
  **giữ ngưỡng mặc định**, và app ghi rõ lý do ("hai phân bố chồng nhau (tách −0,05)").
- **Phát hiện nhầm ngón**: trong tư thế chạm ngón X, nếu ngón Y cũng cho điểm > 0,62 thì báo
  "dễ nhầm với …".
- Lưu bằng SharedPreferences (`handtrack.touch`), chỉ vài số thực; mở app lần sau tự nạp.

---

## 4. Debug & đo trên máy

**Chip Debug** → mỗi ngón một dòng:
`Trỏ touched | 2D 0.18 · 3D 0.21 · điểm 0.91 · jít 0.02 · góc 131° · ≥0.62`
(đủ 2D, 3D, điểm, độ ổn định, góc gập, trạng thái, ngưỡng đang chạy — bật/tắt bất cứ lúc nào)

**Chip Test** → kịch bản 6 pha × 4 s = 24 s:
`Xoè · Chạm trỏ · Chạm giữa · Chạm áp út · Chạm út · Xoè`
Mỗi 250 ms ghi lại ngón nào đang được phát hiện, rồi tự tính **ma trận nhầm lẫn từng ngón**:

```
P  = TP/(TP+FP)    R = TP/(TP+FN)
FPR = FP/(FP+TN)   FNR = 1 − R
+ đếm số sự kiện chạm / rời  → phát hiện phát lặp khi đang giữ
```
Kết quả hiện trên màn hình và bấm **Gửi** để chia sẻ (app không có quyền mạng).

---

## 5. Kết quả kiểm chứng

**96/96 unit test PASS**, trong đó **28 test mới** cho phần này:

| Nhóm | Số test | Nội dung chính |
|---|---|---|
| `TouchGeometryTest` | 7 | chuẩn hoá bề rộng lòng bàn tay, lùi về chiều dài, độ với, góc gập, dữ liệu suy biến → null |
| `TouchFusionTest` | 8 | ánh xạ khoảng cách → điểm, bằng chứng hình học, 2D/3D mâu thuẫn bị hạ điểm, ngưỡng hiển thị đúng |
| `TouchTrackerTest` | 9 | tay xoè không bật · chạm chỉ 1 sự kiện · rời là sự kiện riêng · giữ + nhiễu không phát lại · không nhảy ngón · mất tay ngắn vẫn giữ · ngón cái sai → khoá · dwell theo ms |
| `TouchCalibrationTest` | 4 | tách sạch → có ngưỡng đúng · chồng nhau → **từ chối** · thiếu mẫu → từ chối · percentile bền vững |
| `TouchTestRunTest` | 3 | phát hiện hoàn hảo → P=R=1 · có FP/FN thì tính đúng · phát lặp bị phát hiện |

**Ba lỗi do chính test bắt được trong lúc phát triển** (đã sửa):
1. Công thức hiệu chỉnh **ngược dấu** (lấy `p05_neg − p95_pos` thay vì `p05_pos − p95_neg`) → mọi
   lần hiệu chỉnh đều bị từ chối.
2. Ngưỡng "ra" của 3D bị áp cho 2D khi không có world landmarks → **mất vùng trễ**.
3. Test lộ ra rằng khung thử đặt 3 ngón còn lại trùng vị trí đầu ngón cái → tưởng là lỗi logic,
   thực ra là fixture sai (đã sửa để mỗi test chỉ điều khiển một đại lượng).

---

## 6. Giới hạn trên máy thật (nói thẳng)

1. **Chưa có số liệu thật cho bản 0.2.0.** Bảng P/R/FPR/FNR chỉ có sau khi bạn chạy chip **Test**.
   Mình không suy ra số từ unit test.
2. `worldLandmarks` là **toạ độ 3D do model suy luận**, không phải cảm biến độ sâu. Ngón khuất sau
   lòng bàn tay vẫn không cứu được — chỉ giảm được *hệ quả* (không nhảy ngón, không báo chạm giả).
3. Ảnh hưởng mạnh nhất tới độ chính xác vẫn là **độ phân giải AI**: để 640×360 thì landmark thô,
   ngón cái dễ bị gán sai. Khuyến nghị **1280×720** (thời gian suy luận đo được gần như không đổi).
4. Ánh sáng yếu và chuyển động rất nhanh làm landmark trôi → điểm thấp → **bỏ sót** (an toàn hơn
   báo sai, nhưng vẫn là bỏ sót).
5. Hiệu chỉnh chỉ đúng trong khoảng tư thế đã lấy mẫu; nếu hiệu chỉnh ở tư thế khác thường
   (tay rất nghiêng) thì nên chạy lại.
6. Chỉ hỗ trợ **một bàn tay** cho thao tác.

---

## 7. File thay đổi

**Mới**
- `gesture/PinchFinger.kt` — 4 ngón + chỉ số khớp DIP/PIP để tính góc
- `gesture/TouchGeometry.kt` — chuẩn hoá, khoảng cách 2D/3D, góc gập, hướng, độ ổn định
- `gesture/TouchFusion.kt` — gộp bằng chứng có trọng số + cửa chặn
- `gesture/TouchThresholds.kt` — **một nguồn ngưỡng duy nhất**, có `hysteresis` sinh từ giá trị thật
- `gesture/TouchTracker.kt` — máy trạng thái 5 bước theo thời gian, độc quyền ngón, sự kiện chạm/rời
- `gesture/TouchCalibration.kt` — thu mẫu 5 tư thế + thống kê bền vững + kiểm tra tách biệt
- `gesture/TouchCalibrationStore.kt` — lưu/nạp ngưỡng trong máy
- `gesture/TouchTestRun.kt` — kịch bản test có nhãn + ma trận nhầm lẫn
- `ui/TouchPanel.kt` — tờ hướng dẫn/kết quả + khối Debug
- `app/src/test/.../TouchDetectionTest.kt` — 28 test

**Xoá**
- `gesture/PinchDetector.kt` và `PinchDetectorTest.kt` (thay bằng bộ mới)

**Sửa**
- `MainActivity.kt` — nối tracker, hiệu chỉnh, test, debug, rung, log `touch=`
- `ui/HandTrackScreen.kt` — chip Hiệu chỉnh / Test / Debug, ô sáng, dòng `điểm …`
- `vision/HandLandmarkerManager.kt` (từ bản trước) — đã mang world landmarks qua pipeline

**APK:** `HandTrack-v0.2.0-build10.apk`
**SHA-256:** `8c8b7b82795fd9869bcd8c2dad5c850d939ef55610e6b5c335262d38f50a693e` (tải lại, khớp byte)

---

## 8. Việc cần bạn làm để có số liệu thật

1. Bấm **AI** → chọn **1280×720**.
2. Bấm **Hiệu chỉnh** → làm đúng 5 tư thế → đọc bảng kết quả → **Lưu** (ngón nào "giữ mặc định"
   thì hiệu chỉnh lại ngón đó).
3. Bấm **Test** → làm theo 6 pha → bấm **Gửi** để lấy bảng P/R/FPR/FNR từng ngón.
4. Nếu một ngón có R thấp: bật **Debug**, xem `điểm` lúc chạm thật là bao nhiêu → nói mình biết,
   mình chỉnh trọng số/ngưỡng theo đúng số đó.
