# 用模擬器測試

沒有實體電視時，用 Android TV 模擬器測試。

## 建立模擬器

- 系統映像用 Android 12 TV，1080p、density 320。Apple Silicon 的 Mac 只能跑 arm64 映像
- 啟動參數加 `-crash-report-mode never -no-metrics`：模擬器當過一次之後，下次啟動會跳出當機回報的詢問視窗並卡住開機
- TV 模擬器預設 `hw.screen=no-touch`，滑鼠點擊會被丟掉。想用滑鼠點，把 `~/.android/avd/<名稱>.avd/config.ini` 改成 `hw.screen=multi-touch`，再冷開機（`-no-snapshot-load`）。點擊後會進入觸控模式，選取效果（放大、外框）不會出現，按方向鍵才恢復

## 設為主畫面

Android 12 TV 模擬器上只用 `pm set-home-activity` 不夠：系統桌面的 intent filter 優先權比較高，要先停用它：

```bash
adb shell pm disable-user --user 0 com.google.android.tvlauncher
```

## 常見問題

- **重開後桌面不見了**：剛 `install` 完就關模擬器，重開後系統會把 App 當成已移除（log 出現 `missing scanned package`），主畫面退回 FallbackHome。關之前先 `adb shell sync`，或用 `adb reboot` 重開
- **沒有網路**：模擬器的 Wi-Fi 都走主機上共用的 `netsimd`
  - 不要用 `svc wifi disable/enable` 測斷網：做過之後 `netsimd` 會壞掉，所有模擬器都拿不到 IP，重開模擬器也沒用
  - `emu kill` 後 `netsimd` 不會跟著結束，下次開機會再起一個；兩個並存時 Wi-Fi 會卡在 CONNECTING
  - 兩台模擬器同時開著也容易斷網（原因不明），需要網路的測試只開一台
  - 復原：關掉所有模擬器、`kill -9` 所有 `netsimd`，再冷開機。不要在模擬器開著時停 `netsimd`，模擬器會一起當掉
- 從模擬器連主機上的服務，用 `10.0.2.2`（主機的 127.0.0.1）

## 測試資料與工具

- 測試節目的海報圖要放在 App 讀得到的地方。最簡單是用 `run-as` 寫進 App 的內部資料夾（下面的指令）。放在外部資料夾 `/sdcard/Android/data/<套件>/` 也可以，但要先讓 App 自己建好資料夾，再用 `adb push` 放進去：shell 用 `mkdir`、`cp` 建的資料夾和檔案，App 讀不到；`adb push` 也不能在那裡建新的子資料夾

  ```bash
  adb shell "run-as tw.plaintv.launcher sh -c 'mkdir -p files/test && cat > files/test/p1.jpg'" < p1.jpg
  ```

- 改 Watch Next 測試節目的海報路徑：

  ```bash
  adb shell content update --uri content://android.media.tv/watch_next_program/<id> --bind 'poster_art_uri:s:file\\:///data/data/tw.plaintv.launcher/files/test/p1.jpg'
  ```

  值裡的冒號要用 `\:` 跳脫，否則會報 `Binding not well formed`。這個 provider 的查詢不能帶 `--where`
- `adb shell content query` 只看得到 shell 自己插入的資料，看不到其他 App 發布的推薦；要看 App 發布的資料，直接在桌面上看
- `adb shell service call dreams 1` 立刻啟動螢幕保護程式
- 想看動畫的中間畫面：`screenrecord` 抓不到中間畫格，在模擬器上把動畫縮放調慢（例如 10 倍）再截圖
