# HandTrack — báo cáo: khung AR + kéo bằng chạm ngón cái–trỏ

**Bản:** 0.2.1 (build 11) · **120/120 unit test PASS** (thêm 24 test) · APK 30,3 MB · chỉ quyền `CAMERA`
**Chưa có số liệu máy thật** — phần "test trên máy" ở §7 là việc cần bạn chạy; mình không suy ra từ unit test.

---

## 1. Đã thêm gì

- **Khung AR** ở giữa màn hình, tỉ lệ 3:4, viền cyan phát sáng 3 lớp, **4 góc ngoặc kiểu AR**, đổ bóng,
  nền bán trong suốt, ảnh bên trong (ảnh giữ chỗ tạo sẵn), **1/3 dưới** viền nét đứt + nhãn `KÉO`.
- **Kéo khung** bằng chạm ngón cái–ngón trỏ: chỉ khi điểm chạm **bắt đầu** trong 1/3 dưới; đã kéo thì
  kéo được khắp màn hình; nhả ra thì khung **dừng tại chỗ**.
- **Thứ tự lớp**: camera preview → **khung AR** → khung xương bàn tay → chữ/nút. Nhờ vậy tay đang
  chạm luôn nằm **trên** khung, không bị khung che mất.
- Lớp AR là một `ComposeView` **riêng**, chỉ nó recompose khi kéo; preview và lớp xương là View riêng
  nên không bị đụng tới.

## 2. Máy trạng thái

```
IDLE ──chạm + trung điểm NẰM TRONG 1/3 dưới──► PINCH_CANDIDATE ──ổn định 2 khung & ≥90 ms──► DRAGGING
 ▲                                                     │                                      │
 └────────── hết hoạt ảnh nhả (200 ms) ◄── RELEASING ◄─┴────── nhả chạm / mất tay ────────────┘
```

| Trạng thái | Hành vi |
|---|---|
| `IDLE` | khung đứng yên; chạm ngoài vùng kéo **không làm gì** (không nhấp nháy trạng thái) |
| `PINCH_CANDIDATE` | đã chạm **và** trung điểm trong 1/3 dưới; đòi 2 khung hợp lệ + 90 ms + landmark ổn định; trượt ra khỏi vùng trước khi đủ điều kiện → **huỷ** |
| `DRAGGING` | lưu `grabOffset = tâm khung − điểm chạm`; vị trí = điểm chạm + offset; sự kiện `started` phát **một lần** |
| `RELEASING` | giữ nguyên vị trí cuối, hoạt ảnh 200 ms rồi `IDLE`; mất tay > 180 ms cũng vào đây (`cancelled`) |

**Vùng kích hoạt** (`FrameRect.dragZone()`): `top + height·2/3 … bottom`, và x trong `[left, right]`.
Kiểm tra **chỉ ở thời điểm bắt đầu** — đã kéo thì không mất kéo khi tay ra khỏi vùng.

**Chỉ ngón cái (4) và ngón trỏ (8)**; ngón giữa/áp út/út không tham gia (bộ đếm chạm của 4 ngón
vẫn hoạt động độc lập, không liên quan tới kéo).

## 3. Quy đổi toạ độ (điểm dễ sai nhất)

Dùng lại **chính** `ViewMapper` mà khung xương đang dùng:

```
layout  = ViewMapper.layout(imageWidth, imageHeight, viewWidth, viewHeight)   // FILL_CENTER
x       = ViewMapper.viewX(layout, landmark.x, frame.mirrored)
y       = ViewMapper.viewY(layout, landmark.y)
mid     = ((thumbX + indexX)/2, (thumbY + indexY)/2)
```

- **Xoay**: `HandFrame.imageWidth/Height` là cỡ ảnh **đã xoay thẳng** (FrameConverter lo) → không xoay lần nữa;
  màn ngang thì ảnh là 1280×720 nên công thức tự đúng.
- **Crop/tỉ lệ**: FILL_CENTER y như preview đang hiển thị.
- **Gương**: dùng đúng cờ `frame.mirrored` của khung xương → **không lật hai lần**.
- Test khoá lại: ảnh 720×1280 → view 1080×2400 cho `midX = −135 + x·1350`; bản gương cho `1080 − midX`;
  ảnh ngang 1280×720 → view 2400×1080 cho kết quả đúng công thức.

## 4. Chống giật / mất dấu

- **Làm mượt thích nghi**: `alpha = 0.28 → 0.85` theo tốc độ tay (đứng yên mượt, đi nhanh bám sát) —
  đủ mượt mà không trễ.
- **Không nhảy khi mất dấu**: mất tay ≤ 180 ms thì giữ nguyên; khi tay hiện lại ở chỗ khác, app
  **neo lại** `grabOffset` theo vị trí mới nên khung **đứng yên** thay vì nhảy (có test: lệch < 4 px).
- **> 180 ms** coi như nhả: khung dừng tại vị trí cuối, đánh dấu `cancelled`.
- **Luôn nằm trong màn hình**: mọi lần dời đều ép qua `centredAt(..., bounds)` (lề 12 dp).
- **Xoay máy**: giữ vị trí **tương đối** rồi ép lại vào khung mới, khung vẫn trọn trong màn hình.

## 5. Ngưỡng chỉnh được + đếm kích hoạt nhầm

- Chim **`Pinch 0.32`** trên bảng: `0.24` (chặt) · `0.32` (mặc định) · `0.40` (dễ). Ngưỡng **nhả =
  1,7 × ngưỡng vào** để không rung. Lưu trong máy.
- Kéo **quá ngắn (< 250 ms) và gần như không di chuyển (< 8 px)** → đếm là **kích hoạt nhầm**, ghi
  vào log (`cử chỉ: kích hoạt nhầm … tổng N`) và hiện `pin=N` trong dòng log 1 giây/lần.

## 6. Debug + kiểm chứng

Khối debug (bật bằng chip **Debug**) hiện: trạng thái kéo · khoảng cách chạm (px + tỉ lệ) · trung
điểm · có trong vùng hay không · toạ độ tâm khung.

**24 test mới** (tổng 120/120 PASS), phủ đúng 12 tình huống yêu cầu:

| # | Tình huống | Test |
|---|---|---|
| 1 | chạm ngoài khung → không kéo | `pinchOutsideTheFrameNeverDrags` |
| 2 | chạm 2/3 trên → không kéo | `pinchInUpperTwoThirdsNeverDrags`, `quickPinchInTheUpperPartIsStillRejected` |
| 3 | chạm 1/3 dưới → bắt đầu kéo | `pinchInBottomThirdStartsDragging` |
| 4–6 | kéo trái/phải/lên | `draggingLeftMovesFrameLeft`, `draggingRightMovesFrameRight`, `draggingUpMovesFrameUp` |
| 7 | nhả → dừng, giữ vị trí | `releaseStopsDraggingAndKeepsPosition` |
| 8 | mất dấu tạm thời → không nhảy | `briefTrackingLossDoesNotJumpTheFrame` |
| 9 | mất dấu lâu → nhả an toàn | `prolongedLossReleasesSafely` |
| 10 | kéo tới mép → vẫn hiện | `frameStaysInsideScreenAtEdges` |
| 11 | xoay máy → map vẫn đúng | `rotatingKeepsFrameVisibleAndCentredProportionally`, `landscapeImageUsesTheSameMapping` |
| 12 | gương → hướng kéo đúng | `mirrorFlipsAroundTheViewCentre` |
| + | giữ không kích hoạt lặp | `holdingDoesNotStartTwice` |
| + | đếm kích hoạt nhầm | `shortAccidentalPinchIsCountedAsFalseActivation` |

**Ba lỗi do test bắt được trong lúc làm** (đã sửa): trạng thái nhấp nháy `IDLE↔CANDIDATE` khi chạm
ngoài vùng; khung không dời ở khung đầu nhưng lại trả `newRect = null`; kỳ vọng độ trễ làm mượt
trong test quá chặt (làm mượt *phải* có dư nhỏ).

## 7. Cần đo trên máy thật

Hiệu năng **dự kiến không đổi** vì: không thêm model, không thêm luồng camera, không cấp phát bitmap
mới; mỗi khung chỉ thêm phép tính toạ độ cho **2 landmark** + máy trạng thái (vài chục nano-giây),
và chỉ lớp AR recompose. **Nhưng đó là suy luận** — số thật đọc trên bảng:

1. Mở app, để tay trong khung 20 s → ghi `AI … FPS` và `suy luận … ms` (trước khi kéo).
2. Kéo khung liên tục 20 s → ghi lại hai số đó (sau khi kéo).
3. Bấm **Gửi log** → gửi mình: log có `drag=` và `pin=` để so sánh.

Kịch bản kiểm tra trên máy (6 bước): chạm ngoài khung · chạm 2/3 trên · chạm 1/3 dưới rồi kéo ·
kéo ra 4 mép · nhả giữa chừng · bật **Gương** rồi kéo lại · xoay ngang rồi kéo.

## 8. File thay đổi

**Mới**
- `ar/FrameRect.kt` — hình chữ nhật, vùng kéo 1/3 dưới, ép vào màn hình
- `ar/DragCoordinateMapper.kt` — landmark → pixel overlay (dùng lại `ViewMapper`)
- `ar/DragInteractionController.kt` — máy trạng thái + làm mượt + ân hạn + đếm kích hoạt nhầm
- `ar/ARFrameState.kt` — Compose state vị trí/kích thước, co giãn khi xoay
- `ui/ARFrameOverlay.kt` — vẽ khung AR, viền quang, góc ngoặc, vùng kéo, điểm chạm, debug
- `res/drawable/ar_frame_placeholder.png` — ảnh giữ chỗ (**thay file này là đổi ảnh**)
- `app/src/test/.../DragInteractionTest.kt` — 24 test

**Sửa**
- `MainActivity.kt` — chèn lớp AR giữa preview và khung xương, nối bộ điều khiển, log `drag=`, `pin=`
- `ui/HandTrackScreen.kt` — chip `Pinch …`, truyền trạng thái
- `data/DisplaySettings.kt` — `pinchEnter` (0,24/0,32/0,40), lưu trong máy

**APK:** `HandTrack-v0.2.1-build11.apk`
**SHA-256:** `70b86555b53d80bbc2432bb8f1a21b87e3e49116b51cfb9596bcb20c69c17a91` (tải lại, khớp byte)
