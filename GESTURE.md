# HandTrack — báo cáo tính năng "chạm đầu ngón"

**Bản:** 0.1.8 (build 9) · `vn.duymoicode.handtrack` · 77/77 unit test PASS
**Trạng thái:** đã chạy được trên máy thật (FPS 30, suy luận ~18–22 ms), độ chính xác đã qua
hai vòng sửa dựa trên **số đo thật**, không phải đoán.

---

## 1. Tính năng

Dùng **đầu ngón cái chạm vào đầu một trong bốn ngón** (trỏ, giữa, áp út, út). Khi chạm:

- **ô tương ứng bật sáng** (4 ô ở mép phải màn hình, màu trùng marker trên khung xương:
  trỏ cyan · giữa vàng · áp út tím · út hồng),
- **một cái rung nhẹ** xác nhận,
- **một sự kiện được phát ra** — mỗi lần chạm đúng **một lần** (cạnh lên), giữ nguyên ngón
  không phát lại. Đây là móc để gắn hành động thật sau này (âm thanh, nút bấm, lệnh…).

## 2. Đường đi của dữ liệu

```
CameraX (1280×720 RGBA) → FrameConverter (xoay + thu nhỏ, 1 lần vẽ)
   → MediaPipe HandLandmarker (LIVE_STREAM, GPU) → 21 landmark 2D + 21 landmark 3D (mét)
   → HandTrackingProcessor (chặn khớp nhảy cóc + lọc One Euro)
   → PinchDetector (3 lớp kiểm tra) → mặt nạ 4 bit → 4 ô sáng + rung
```

Ô sáng chỉ được đẩy lên giao diện khi **mặt nạ đổi**, không phải mỗi khung → không
recomposition mỗi khung, không ảnh hưởng FPS.

## 3. Ba lớp kiểm tra (phần cốt lõi)

Một lớp là không đủ — bản đầu chỉ dùng khoảng cách 2D và đã báo chạm sai.

**Lớp 1 — khoảng cách 3D thật.** MediaPipe trả kèm *world landmarks*: 21 điểm trong không gian
3 chiều, đơn vị mét, gốc ở bàn tay. Đây chính là "mô hình tay 3 chiều" — không cần dựng riêng.
Khoảng cách 3D **không co lại** khi bàn tay nghiêng so với camera, còn khoảng cách 2D trên ảnh
thì co → đây là nguồn báo chạm sai phổ biến nhất.

**Lớp 2 — khoảng cách 2D phải cũng nhỏ.** Điều kiện **AND**: hai cách nhìn khác nhau cùng đồng ý
thì mới tính là chạm.

**Lớp 3 — độ với của ngón cái.** Khoảng cách đầu ngón cái → cổ tay, chia theo lòng bàn tay.
Nếu < 1,0 lần lòng bàn tay thì model đang gán **sai** ngón cái (nằm gọn trong lòng bàn tay) →
**khoá toàn bộ nhận thao tác** và hiện cảnh báo, thay vì bật loạn 4 ô.

Mọi khoảng cách đều chia cho **kích thước lòng bàn tay** (cổ tay → gốc ngón giữa) nên một ngưỡng
dùng được cả khi tay gần hay xa camera.

### Chống nhấp nháy
- **Trễ Schmitt**: ngưỡng vào khác ngưỡng ra — không có nó thì khung nào cũng bật/tắt qua lại.
- **Giữ 2 khung** (~66 ms ở 30 FPS) mới chốt trạng thái.
- **Lưu sáng 350 ms** sau khi rời để mắt kịp thấy.

## 4. Ngưỡng — lấy từ đo thật, không phải chọn theo cảm tính

Chạy chính `hand_landmarker.task` trong APK lên 10 ảnh bàn tay **ngón xoè** (không chạm):

| Đại lượng | Nhỏ nhất | Trung vị |
|---|---|---|
| Tỉ lệ 2D (đầu ngón cái ↔ đầu ngón) | **0,82** | 1,17 |
| Tỉ lệ 3D | **0,69** | 0,88 |
| Độ với ngón cái | **1,17** | 1,25 |

⇒ Chọn: **3D vào < 0,45 · ra > 0,60** · **2D vào < 0,60 · ra > 0,75** · **độ với ≥ 1,00**.
Mọi ngưỡng đều cách giá trị thực đo của tư thế "không chạm" một khoảng an toàn rõ ràng.

## 5. Hai lỗi thật đã tìm ra và sửa

**Lỗi 1 — 4 ô sáng khi ngón còn xoè (bản 0.1.7).**
Triệu chứng: ảnh chụp cho thấy ngón xoè hết mà cả 4 ô đều sáng. Đoán ban đầu là "ngưỡng quá cao" —
nhưng đo thật cho thấy ngưỡng cũ (0,55) còn **thấp hơn** mức 0,82 của tay xoè, tức ngưỡng không sai.
Nguyên nhân thật: model gán **đầu ngón cái nằm giữa lòng bàn tay** (nhìn ảnh thấy rõ chấm đỏ ở giữa
lòng bàn tay), nên mọi khoảng cách đều ngắn. Yếu tố làm nặng thêm: ảnh chụp đang để **AI 640×360** —
hạ độ phân giải gần như **không** giúp tốc độ (17,8 vs 22 ms) nhưng landmark kém chính xác hơn.
→ Sửa bằng lớp 3 (độ với ngón cái) + dùng 3D + khuyến nghị trả AI về 1280×720.

**Lỗi 2 — mất vùng trễ (do chính test bắt được, bản 0.1.8).**
Khi máy không trả world landmarks, `ratio3d` được gán bằng `ratio2d`; ngưỡng "ra" của 3D (0,60) lại
được áp cho 2D nên **ngưỡng ra ≤ ngưỡng vào** → ô vừa sáng đã tắt ngay. Sửa: không có dữ liệu 3D
thì chỉ so với ngưỡng 2D.

**Lỗi phụ (bản 0.1.7):** dùng mốc thời gian 0 làm "chưa từng chạm" khiến **cả 4 ô sáng ngay khi mở
app**. Sửa bằng cờ "đã từng chạm" riêng cho từng ngón.

## 6. Kiểm chứng

**12 test riêng cho tính năng** (tổng bộ test: 77/77 PASS):

| Test | Điều được khoá |
|---|---|
| `touchingFingertipTriggersAfterHoldFramesAndOnlyOnce` | đúng ngón, đúng 1 sự kiện, không phát lại |
| `fingersNearButNotTouchingDoNotTrigger` | ngón chỉ ở gần thì không bật |
| `hysteresisPreventsFlickerInTheMiddleZone` | dao động trong vùng trễ không nhấp nháy |
| `releaseTurnsBoxOffButKeepsAfterglow` | rời ra thì tắt logic, ô còn lưu sáng |
| `eachFingerLightsItsOwnBoxIndependently` | 4 ngón độc lập |
| `noHandTurnsEverythingOff` | mất tay thì tắt hết |
| `ratioIsExposedForCalibration` | số tỉ lệ hiển thị đúng để chỉnh ngưỡng |
| `threeDimensionalDataIsUsedWhenPresent` | dùng 3D khi có |
| `flatLookingTouchIsRejectedWhenDepthSaysApart` | 2D nhỏ nhưng 3D lớn → **không** bật |
| `thumbCollapsedIntoPalmBlocksAllGestureDetection` | ngón cái bị gán sai → khoá hết |
| `collapsedThumbAlsoBlockedWithoutWorldData` | khoá được cả khi không có 3D |
| `openHandRatiosStayAboveRealWorldMinimum` | ngưỡng thấp hơn giá trị thực của tay xoè |

## 7. Chẩn đoán trên máy

Dòng thứ hai của bảng có thêm `chạm 0.42 (3D)` = tỉ lệ nhỏ nhất trong 4 ngón:

- **< 0,45** → đang tính là chạm
- **0,45 – 0,75** → đang ở vùng trễ
- **> 0,75** → rõ ràng không chạm

Khi ngón cái bị model gán sai, bảng hiện cảnh báo vàng: *"Ngón cái bị model gán sai (nằm trong lòng
bàn tay) — tạm khoá nhận thao tác."*

## 8. Giới hạn (nói rõ để không hứa quá)

| Giới hạn | Vì sao |
|---|---|
| Ngón nằm **sau** lòng bàn tay không nhận được | Model không có cảm biến độ sâu; ngón bị che thì không có dữ liệu. 3D của MediaPipe là *suy luận* từ ảnh, không phải đo |
| Chỉ dùng bàn tay đầu tiên | Hai tay cùng lúc chưa hỗ trợ cho thao tác |
| Chỉ phát sự kiện lúc **chạm vào** | Chưa có sự kiện "nhả ra"; dễ thêm khi cần |
| Ngưỡng là hằng số chung | Bàn tay rất to/nhỏ hoặc góc rất chéo có thể cần chỉnh; số `chạm …` là căn cứ để chỉnh |
| Rung phụ thuộc cài đặt hệ thống | Máy tắt rung thì không có phản hồi xúc giác (ô sáng vẫn đúng) |

## 9. Hướng tiếp theo (chờ bạn chọn)

1. **Gắn hành động thật** vào từng sự kiện (mỗi ngón một việc) — hiện chỉ bật ô sáng.
2. **Sự kiện nhả** (chạm rồi nhả) để làm nút nhấn giữ.
3. **Đếm số lần chạm** hiện trong ô, hoặc **thời gian giữ** để phân biệt chạm nhanh / giữ.
4. **Hai tay**: mỗi tay một bộ 4 ô.
5. **Tự chỉnh ngưỡng**: nút "lấy mẫu" — người dùng chạm thật 3 lần, app lấy trung bình tỉ lệ đo
   được rồi đặt ngưỡng theo chính tay đó (bỏ hẳn ngưỡng hằng số).

## 10. File liên quan

- `gesture/PinchDetector.kt` — 3 lớp kiểm tra, trễ Schmitt, lưu sáng, đếm sự kiện (thuần Kotlin, test được)
- `vision/HandLandmarkerManager.kt` — đọc thêm `worldLandmarks` (3D) từ kết quả MediaPipe
- `vision/HandTrackingProcessor.kt`, `model/Hand.kt` — mang toạ độ 3D qua pipeline
- `ui/HandTrackScreen.kt` — 4 ô sáng + dòng `chạm …` + cảnh báo ngón cái
- `MainActivity.kt` — nối sự kiện, rung, chỉ đẩy giao diện khi trạng thái đổi
- `app/src/test/.../PinchDetectorTest.kt` — 12 test
- Công cụ đo ngoài repo: `/root/handtest/measure_thresholds.py` (đo 2D/3D trên ảnh thật)

**APK:** `HandTrack-v0.1.8-build9.apk` · SHA-256 `308b2f64c2e3b7da604754bcfc252ae53dce208663aa95f8f7b68c2636f79cf3`
(đã tải lại, khớp byte) · chỉ quyền `CAMERA` · không quyền mạng
