# AirPods Companion (Android 16 / API 36)

Ứng dụng Android viết bằng **Kotlin + Jetpack Compose (Material 3)** mang trải nghiệm **AirPods giống iPhone** lên **Android 16 (không cần root)**: đọc pin Trái/Phải/Hộp sạc, Popup mở nắp nổi, Tự dừng/phát nhạc khi tháo tai, Widget màn hình chính, Quick Settings Tile, Đọc thông báo TTS, Tìm AirPods (Radar BLE + Phát tiếng riêng từng bên), và **Hỗ trợ nghe gọi HFP + Tắt/Từ chối cuộc gọi bằng nút bóp 2 bên tai nghe**.

> **Lưu ý về đời máy:** AirPods Pro thế hệ 1 (thường được nhắc đến là đời 2018–2019, Apple ra mắt tháng 10/2019) sử dụng mã model **`0x0E20`**. Ứng dụng hỗ trợ đầy đủ **AirPods Pro Gen 1 (`0x0E20`)** và tất cả các đời AirPods khác (AirPods 1/2/3/4, AirPods Pro 2 Lightning/USB-C, AirPods Max).

---

## Tính năng đầy đủ (4 tab)

### 1. Tab **Pin**
- Giám sát kết nối Bluetooth Classic (`A2DP` / `HEADSET`) và đọc mức pin chung HFP dự phòng.
- Giải mã gói tin **Apple Continuity Proximity Pairing (`0x004C`, header `0x07 0x19`, 27 byte)** bằng bộ lọc phần cứng BLE.
- Hiển thị % pin **Tai trái**, **Tai phải**, **Hộp sạc** (nấc 10% theo giới hạn phần cứng Apple), cờ đảo kênh `isFlipped`, trạng thái **Đang sạc**, **Trong tai**, **Nắp mở/đóng**, và cache pin hộp sạc 2 phút khi đóng nắp.
- Bảng chẩn đoán raw hex BLE 27 byte và nút **Xem thử Popup mở nắp**.

### 2. Tab **Tính năng**
- **Popup mở nắp kiểu iPhone (`PopupOverlayManager`)**: Tự động hiện cửa sổ nổi phía dưới màn hình khi mở nắp hộp sạc hoặc vừa kết nối Bluetooth (có cooldown 15s chống spam).
- **Tự dừng / phát khi tháo tai nghe (`EarDetectionStateMachine`)**: 3 chế độ (*Tắt* / *Tháo 1 tai* / *Tháo 2 tai*), tự động debounce chống nhiễu và bỏ qua khi đang gọi điện.
- **Đọc thông báo qua tai nghe (`SpeechAnnouncer` + `AirPodsNotificationListener`)**: Tự động đọc tin nhắn tiếng Việt bằng Text-to-Speech khi đeo AirPods (có tuỳ chọn *Chỉ đọc khi đang đeo* và tự giảm âm lượng nhạc *audio ducking*).
- **Theo dõi nền & Thanh thông báo (`AirPodsMonitorService`)**: Foreground Service chuẩn Android 16 (`connectedDevice`) với nút **Dừng** trên thanh thông báo.
- **Widget màn hình chính (`AirPodsBatteryWidgetProvider`)**: Thêm widget *AirPods Battery* từ màn hình chính Android.
- **Ô Cài đặt nhanh (`AirPodsQuickSettingsTile`)**: Xem nhanh `T:90% P:80% H:70%` và bật/tắt theo dõi nền bằng 1 chạm.

### 3. Tab **Cuộc gọi**
- **Kiểm tra & định tuyến nghe gọi AirPods (`AirPodsCallManager`)**: Kiểm tra cấu hình **HFP (Phone Calls)**, tự động chuyển loa thoại & mic sang AirPods bằng API mới của Android 16 (`AudioManager.setCommunicationDevice`), và nút **Thử loa thoại** phát âm báo qua đường tiếng cuộc gọi.
- **Tắt / từ chối / nhận cuộc gọi bằng nút bóp 2 bên tai (`CallButtonInterpreter`)**:
  - Hỗ trợ **cả tai Trái lẫn tai Phải** thông qua `MediaSession` + `TelecomManager` (cuộc gọi thường) **và** nhấn trực tiếp nút hành động trên thông báo cuộc gọi cho **VoIP (Zalo, Messenger, WhatsApp, Telegram, Viber)**.
  - Tuỳ chỉnh thao tác bóp 1 lần khi có cuộc gọi đến: **Nhận cuộc gọi** hoặc **Từ chối ngay**.
  - Bóp **2 lần** khi có cuộc gọi đến → **Từ chối cuộc gọi**.
  - Bóp **1 lần** khi đang trong cuộc gọi → **Kết thúc cuộc gọi**.
- **Đọc tên người gọi đến**: Đọc thông báo cuộc gọi qua AirPods bằng giọng nói tiếng Việt.

### 4. Tab **Tìm**
- **Radar khoảng cách BLE (`RssiDistanceEstimator`)**: Làm mượt tín hiệu RSSI bằng EMA và ước lượng khoảng cách (*Rất gần < 0.5m* → *Xa > 5m*).
- **Phát âm thanh tìm AirPods (`AirPodsFinderPlayer`)**: Phát tiếng bíp stereo tần số cao riêng biệt **Tai trái**, **Tai phải** hoặc **Cả 2 tai**. *(Hãy tháo tai nghe khỏi tai trước khi phát!)*
- **Bộ lọc BLE**: Chọn *Tất cả AirPods* hoặc *Chỉ Pro Gen 1 (`0x0E20`)*, chỉnh ngưỡng RSSI (`-90` đến `-45 dBm`), và chọn thủ công thiết bị Bluetooth đã ghép nối.

---

## Giới hạn thực tế trên Android 16 chưa root

- **Chống ồn (ANC) ↔ Xuyên âm**: Android 16 chưa root chặn quyền hệ thống `BLUETOOTH_PRIVILEGED` để mở kênh độc quyền Apple AAP (`L2CAP PSM 0x1001`), nên bạn không thể chuyển ANC bằng nút bấm trên màn hình app — nhưng vẫn **chuyển trực tiếp bằng cách bóp giữ thân tai nghe AirPods Pro**.
- **Độ chính xác pin BLE**: Phần cứng Apple chỉ phát pin theo nấc **10%** qua gói tin BLE (muốn đọc từng 1% cần L2CAP AAP).
- **Lệnh kết thúc cuộc gọi thường**: Trên một số ROM hãng, Android hạn chế app bên thứ ba gọi `TelecomManager.endCall()` trực tiếp. Khi đó, thao tác **bóp thân tai nghe chuẩn HFP gốc của hệ thống Android** vẫn hoạt động bình thường cho cuộc gọi thường, và ứng dụng bổ sung đầy đủ nút Nhận/Từ chối cho cuộc gọi **VoIP** qua quyền *Truy cập thông báo*.

---

## Quyền ứng dụng sử dụng

| Quyền | Mục đích |
| --- | --- |
| `BLUETOOTH_SCAN` (`neverForLocation`) & `BLUETOOTH_CONNECT` | Phát hiện AirPods và đọc pin BLE (không cần quyền vị trí trên Android 12–16) |
| `POST_NOTIFICATIONS` & `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Hiển thị thanh thông báo % pin liên tục |
| `SYSTEM_ALERT_WINDOW` | Hiển thị Popup mở nắp kiểu iPhone nổi trên màn hình |
| `READ_PHONE_STATE` & `ANSWER_PHONE_CALLS` | Theo dõi trạng thái cuộc gọi và nhận/từ chối/kết thúc bằng nút tai nghe |
| `MODIFY_AUDIO_SETTINGS` | Tự chuyển loa thoại & mic sang AirPods khi nghe gọi |
| Notification Listener Access | Đọc thông báo, đọc tên người gọi và bấm nút Nhận/Từ chối cuộc gọi VoIP |

---

## Cách mở, build và cài lên điện thoại

1. Cài đặt **Android Studio** phiên bản mới nhất hỗ trợ **Android 16 (API 36)** (tự cài kèm JDK 17 và Android SDK 36).
2. Mở thư mục `d:\air pod android` trong Android Studio và nhấn **Sync Project with Gradle Files**.
   - Dự án dùng `gradle/libs.versions.toml` (AGP `8.10.0`, Kotlin `2.1.0`, `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`).
3. Chạy unit test: `.\gradlew.bat testDebugUnitTest` (hoặc chạy trực tiếp trong Android Studio).
4. Kết nối điện thoại Android 16 (USB / Wireless Debugging) và nhấn **Run ▶** (hoặc `.\gradlew.bat assembleDebug`).
