# Good Lock A26 Manager (Mã nguồn mở)

Ứng dụng Android (Kotlin / Material 3) tự chủ hoàn toàn mã nguồn, hỗ trợ **Samsung Galaxy A26 5G (`SM-A266B`, One UI 9 / Android 17 - SDK 37)** tải và cài đặt các module Good Lock trực tiếp từ máy chủ Samsung mà không cần Galaxy Store hay đăng nhập tài khoản Samsung.

## Tải file APK cài đặt ngay
- **Tải trực tiếp APK đã ký (`v1.0.0-a26`):** [GoodLockA26Manager.apk](https://github.com/haocv95-netizen/goodlock-a26-manager/raw/main/releases/GoodLockA26Manager.apk)
- **SHA-256:** `412b3d1e2767925905fa288b7ca954861980c8772996dc4dfc1cb4544a7c64c2`

## Tính năng chính
- **Không cần đăng nhập tài khoản Samsung / Galaxy Store:** Truy vấn trực tiếp danh mục và liên kết tải từ máy chủ Samsung (`vas.samsungapps.com`) bằng cấu hình thiết bị giả lập theo SDK (mặc định: `SM-S948B`, `sdkVer=37`, `oneUiVersion=90500`, `csc=EUX`, có thể tùy chỉnh trong mục **Cấu hình**).
- **Cài ứng dụng không xác định:** Khai báo `REQUEST_INSTALL_PACKAGES` và kiểm tra trực tiếp `canRequestPackageInstalls()`, mở nhanh màn hình cấp quyền hệ thống.
- **Truy cập bộ nhớ máy:** Khai báo `MANAGE_EXTERNAL_STORAGE` (Android 11–17) và `READ/WRITE_EXTERNAL_STORAGE` (Android <= 12), lưu tệp APK module tại `Download/GoodLockA26` để dễ quản lý/cài lại.
- **Cài đặt qua trình cài đặt Android (`PackageInstaller`):** Hỗ trợ `PackageInstaller.Session` kèm thông báo nền `ModuleDownloadService`, hoặc chuyển sang mở trình cài đặt hệ thống qua `FileProvider` trong Cấu hình.
- **Mở module không có icon launcher:** Tự động dò Activity khả dụng của từng plugin Good Lock (QuickStar, Home Up, NavStar, LockStar, MultiStar...) để mở trực tiếp.

## Biên dịch từ mã nguồn
```bash
gradle assembleRelease
```
File APK ký sẵn sẽ nằm tại `app/build/outputs/apk/release/app-release.apk`.
