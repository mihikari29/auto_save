# YouTube Auto Save

Ứng dụng Windows viết bằng **Java 17 (Swing + FlatLaf)** giúp tải video lẻ hoặc playlist YouTube về máy ở định dạng **MP3 (128, 192 hoặc 320 kbps)** hoặc **MP4**. Bạn có thể ghép các bài trong playlist thành một tệp MP3 với ảnh bìa và các chương theo bài.

## Bắt đầu nhanh trên Windows

1. Cài [JDK 17](https://adoptium.net/temurin/releases/?version=17) và [Apache Maven 3.8 trở lên](https://maven.apache.org/install.html). Thêm thư mục `bin` của Java và Maven vào `Path`, đặt `JAVA_HOME` trỏ tới thư mục JDK, rồi mở PowerShell mới. Kiểm tra bằng `java -version` và `mvn -version`.
2. Để clone, cài [Git cho Windows](https://git-scm.com/download/win). Trên trang GitHub của dự án, mở **Code** và sao chép URL HTTPS. Chạy các lệnh sau, thay `URL_HTTPS_CUA_REPO` bằng URL vừa sao chép. Bạn cũng có thể chọn **Download ZIP**, giải nén rồi mở PowerShell ở thư mục có `pom.xml`.

   ```powershell
   git clone URL_HTTPS_CUA_REPO auto_save
   cd auto_save
   ```

3. Tạo thư mục `tools` cạnh `pom.xml`. Tải `yt-dlp.exe` từ [yt-dlp Releases](https://github.com/yt-dlp/yt-dlp/releases) vào `tools`. Tải `ffmpeg-release-essentials.zip` từ [FFmpeg Builds](https://www.gyan.dev/ffmpeg/builds/), giải nén và chép `bin\ffmpeg.exe` vào cùng thư mục. Kiểm tra có đủ `tools\yt-dlp.exe` và `tools\ffmpeg.exe`.
4. Tại thư mục có `pom.xml`, biên dịch và chạy ứng dụng.

   ```powershell
   mvn clean compile
   mvn exec:java
   ```

5. Dán link YouTube, chọn MP3 hoặc MP4 và bấm **Bắt đầu tải**. Thư mục mặc định là `<USER_HOME>\YouTube\Auto_save`, với `<USER_HOME>` là thư mục hồ sơ Windows của bạn. Dùng nút **Chọn...** để chọn một thư mục khác trên ổ đĩa cục bộ.

---

## Tính năng chính

* **Nhận diện link thông minh:**
  * Tự động phân biệt link bài hát đơn, link danh sách phát, hoặc link kết hợp (đang mở 1 bài nằm trong playlist — ứng dụng sẽ hiển thị hộp thoại hỏi tải 1 bài hay tải toàn bộ playlist).
* **Tải đa luồng có kiểm soát:**
  * Mặc định tải song song 3 luồng để hạn chế lỗi giới hạn yêu cầu (`HTTP 429`).
  * Bỏ qua video đã tải hoàn tất dựa trên ID video, định dạng, bitrate và tùy chọn ảnh bìa khi chạy lại playlist. Tệp cũ được kiểm tra bằng FFmpeg trước khi dùng tiếp.
  * Lưu lịch sử tải cục bộ trong thư mục lưu.
  * Trước khi tải playlist, hiển thị số bài khả dụng, bài đã có, bài mới, mục trùng và video ẩn/xóa. Mục video trùng chỉ được tải một lần sau khi người dùng xác nhận.
  * Quản lý lịch sử tải: mở thư mục chứa tệp, xóa bản ghi riêng lẻ hoặc dọn bản ghi có tệp đã mất. Các thao tác này không xóa file media.
  * Lựa chọn định dạng, bitrate, ảnh bìa, bỏ qua bài đã tải và tùy chọn ghép được lưu giữa các lần mở ứng dụng trong `%LOCALAPPDATA%\YouTubeAutoSave\preferences.properties`.
  * Tự động bỏ qua các video đã bị ẩn hoặc xóa trong playlist mà không làm gián đoạn quá trình tải.
  * Chọn bitrate MP3 128, 192 hoặc 320 kbps và tùy chọn nhúng ảnh thumbnail YouTube làm ảnh bìa.
* **Lưu trữ cục bộ (Local-first):**
  * Thư mục mặc định `<USER_HOME>\YouTube\Auto_save` được tính từ hồ sơ người dùng. Ứng dụng kiểm tra cả đích thực của đường dẫn để tránh OneDrive.
  * Tự động tạo thư mục con theo tên playlist và đánh số thứ tự `001 - Tên bài hát.mp3` để giữ nguyên thứ tự phát. ID playlist giúp phân biệt những playlist trùng tên.
* **Ghép tất cả file MP3 thành 1 file duy nhất:**
  * Sử dụng `FFmpeg` ghép nối và chuẩn hóa tần số lấy mẫu (`44100Hz` Stereo) thành file `<Ten_Playlist>_FULL_PLAYLIST.mp3`.
  * Tệp tổng dùng ID3v2.3. Ứng dụng lấy một ảnh bìa từ bài đầu tiên có ảnh đọc được theo thứ tự playlist. Bật **Nhúng ảnh bìa MP3** trước khi tải để đưa thumbnail vào các bài nguồn.
  * Mỗi bài có một chương với tên và mốc lấy từ âm thanh đã chuẩn hóa. Trình phát hỗ trợ chương MP3 có thể chuyển tới bài. Tệp `tracklist.txt` cung cấp các mốc để tra cứu.
  * Với hơn 255 chương, FFmpeg 9.1 vẫn ghi từng chương nhưng mục lục ID3 có thể hiển thị thiếu trong một số trình phát. Tất cả mốc vẫn có trong `tracklist.txt`.
  * Ghép playlist dùng khoảng 635 MB dung lượng tạm mỗi giờ âm thanh ở 44,1 kHz stereo, ngoài dung lượng của MP3 tổng. Ứng dụng dọn thư mục tạm khi thao tác kết thúc.
  * Playlist chỉ có một bài cũng tạo file MP3 tổng và `tracklist.txt`.
  * Tùy chọn xóa các file MP3 lẻ sau khi ghép xong để tiết kiệm dung lượng ổ cứng.

---

## Cấu trúc thư mục

```text
auto_save\
├── pom.xml
├── AGENTS.md
├── README.md
├── LICENSE
├── tools\
│   ├── yt-dlp.exe
│   └── ffmpeg.exe
└── src\
    └── main\
        ├── java\com\minh\autosave\
        │   ├── App.java                 # Điểm khởi chạy ứng dụng
        │   ├── config\AppConfig.java    # Đọc cấu hình từ application.properties
        │   ├── model\                   # Các lớp dữ liệu (TrackItem, PlaylistInfo, Enum)
        │   ├── service\                 # Nghiệp vụ quét metadata, tải đa luồng, ghép MP3
        │   ├── ui\                      # Giao diện Swing + FlatLaf
        │   └── util\                    # Phân tích URL, làm sạch tên file, chạy tiến trình CLI
        └── resources\
            └── application.properties   # Cấu hình mặc định của hệ thống
```

---

## Tùy chỉnh cấu hình

Bạn có thể thay đổi các thông số trong `src/main/resources/application.properties`. Để trống `app.default.save.dir` để dùng `<USER_HOME>\YouTube\Auto_save`, hoặc điền đường dẫn cục bộ như `D:/Media/Auto_save`. Nếu đường dẫn mặc định trỏ vào OneDrive, hãy chọn một thư mục cục bộ trong ứng dụng.

```properties
# Để trống để dùng <USER_HOME>\YouTube\Auto_save trên ổ đĩa cục bộ.
app.default.save.dir=

# Đường dẫn tới yt-dlp và ffmpeg
app.tools.ytdlp=tools\\yt-dlp.exe
app.tools.ffmpeg=tools\\ffmpeg.exe

# Số luồng tải song song (từ 2 đến 4)
app.download.threads=3

# Chất lượng âm thanh MP3 và tần số lấy mẫu khi ghép file
app.audio.bitrate=320K
app.audio.samplerate=44100
```

Các lựa chọn trong giao diện được lưu riêng dưới AppData cục bộ của Windows. Sau khi sửa cấu hình, chạy lại `mvn clean compile` và `mvn exec:java` để áp dụng.

---

## Xử lý sự cố thường gặp

* Kiểm tra `tools\yt-dlp.exe` và `tools\ffmpeg.exe` cạnh `pom.xml` nếu ứng dụng báo thiếu công cụ.
* Dùng nút **Cập nhật yt-dlp** hoặc lệnh sau nếu YouTube thay đổi cách phục vụ video.

  ```powershell
  .\tools\yt-dlp.exe --encoding utf-8 -U
  ```

* Nếu yt-dlp báo thiếu môi trường JavaScript, cài Deno và thêm vào `Path` theo [hướng dẫn của yt-dlp](https://github.com/yt-dlp/yt-dlp/wiki/EJS), rồi mở lại ứng dụng.

## Giấy phép

Mã nguồn dự án dùng [giấy phép MIT](LICENSE). yt-dlp và FFmpeg được tải riêng theo giấy phép của từng công cụ.
