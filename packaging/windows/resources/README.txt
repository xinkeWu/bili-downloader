在运行 `build-windows.ps1` 之前，请将 `ffmpeg.exe` 放到此目录。

该文件会被复制到 jpackage 镜像中。打包时，`ffmpeg.exe` 会放在应用 jar
旁边（`app/ffmpeg.exe`），程序会优先使用它，而不是系统 PATH 中的 ffmpeg。
