Place `ffmpeg.exe` here before running `build-windows.ps1`.

This file will be copied into the jpackage image. When packaging, `ffmpeg.exe`
will be placed next to the application jar (app/ffmpeg.exe), and the app will
prefer it over system PATH.

