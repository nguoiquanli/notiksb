# ✨ Notik SB

Tùy biến thanh trạng thái và thông báo trên Samsung One UI bằng LSPosed.

![Android](https://img.shields.io/badge/Android-14%2B-3DDC84?logo=android&logoColor=white) ![LSPosed](https://img.shields.io/badge/LSPosed-API%20102-blue)

[⬇️ Tải APK](https://github.com/nguoiquanli/notiksb/releases/latest) · [🧩 Kho LSPosed](https://github.com/Xposed-Modules-Repo/cv.nguoiquanli.notiksb)

## Khả năng

| | Tính năng |
| --- | --- |
| 📌 Thông báo | Ghim hoặc tự mở rộng thông báo đã chọn. |
| 📶 Thanh trạng thái | Chia hai hàng, tùy chỉnh đồng hồ, ngày, biểu tượng và pin. |
| ⚡ Tốc độ mạng | Hiện tải lên và tải xuống; chỉnh đơn vị, bố cục, cỡ chữ. |
| 👆 Cử chỉ | Vuốt chỉnh độ sáng; chạm hai lần để tắt màn hình. |
| 🔄 Tiến trình | Thanh hoặc vòng tròn cho tải xuống, nhạc và bộ hẹn giờ được hỗ trợ. |
| 💾 Cấu hình | Sao lưu và khôi phục thiết lập cùng quy tắc thông báo. |

## Tương thích

| One UI | Android | Đánh giá |
| --- | --- | --- |
| 6.x | 14 | Có thể dùng; cần thử trên thiết bị. |
| 7.x | 15 | Có thể dùng; cần thử trên thiết bị. |
| 8.x | 16 | Cấu hình tham chiếu. |

Các hook phụ thuộc SystemUI của từng máy và bản firmware.

## Cài đặt

1. Cài [APK đã ký](https://github.com/nguoiquanli/notiksb/releases/latest).
2. Bật module trong LSPosed và chọn phạm vi `com.android.systemui`.
3. Cấp quyền truy cập thông báo; khởi động lại SystemUI khi ứng dụng nhắc.

Ứng dụng có thể chạy không cần LSPosed để hiển thị tiến trình qua lớp phủ. Tính năng này có thể cần quyền hiển thị trên ứng dụng khác; lớp phủ màn hình khóa cần dịch vụ Trợ năng tùy chọn.

## Phát triển

```sh
gradle :app:assembleRelease
```

Bản build cục bộ chưa ký. [Workflow phát hành](.github/workflows/release.yml) ký APK, tạo release và đồng bộ mã nguồn cùng APK sang [repo LSPosed](https://github.com/Xposed-Modules-Repo/cv.nguoiquanli.notiksb). Cần bốn secret ký APK (`KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEYSTORE_ALIAS`, `KEYSTORE_ENTRY_PASSWORD`) và `LSPOSED_REPO_SYNC` có quyền ghi repo đích.

Mã nguồn theo [GPL-3.0](LICENSE.txt). Tác giả: [nguoiquanli](https://github.com/nguoiquanli).
