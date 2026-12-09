# plain-tv-launcher（我的電視桌面）

A lightweight, ad-free Android TV launcher written in plain Java. The UI is in Traditional Chinese.

輕量、免費、無廣告的 Android TV 桌面（launcher）。純 Java、沒有任何第三方函式庫，介面全部用程式建立，適合記憶體只有 2GB 左右的電視。

> 本專案是個人開發的非官方作品，與小米（Xiaomi）、Google 及文中提到的任何 App 都沒有關係。「Mi」「MiTV」是小米的商標，這裡只用來說明開發時使用的電視。

## 功能

- **繼續觀看**：讀取各 App 發布到 Android TV「Watch Next」的節目，顯示海報與觀看進度。可調最多張數、直式海報、每個畫面張數、節目名稱、來源 App、標題與對齊
- **推薦**：各 App 發布到首頁的推薦節目（預設關，在設定的「分類」打開），選項和繼續觀看相同
- **直播電視、輸入來源**：電視直播 App 掃描到的頻道，以及 HDMI 等輸入來源，按下就切過去（預設關，在設定的「分類」打開）
- **常用**：按「＋」一次勾選多個 App 加入；長按或按遙控器選單鍵，從右側滑出的選單可以加入、移除、調整順序。可以固定在第一個畫面的底部、依名稱或最近使用排序、改成多排或直排、調整對齊與背景（形狀、顏色）
- **自動分類與自訂分類**：依已知的套件名與 App 類別分成串流影音、音樂、遊戲、電視與工具；之後可以改標題、新增或刪除分類（新增時可以先設好標題、App、位置與版面，按儲存才建立），長按 App 選「移到其他分類」。新裝的 App 會自動放進對應的分類
- **分類的開關與順序**：首頁上的每個分類（繼續觀看、常用、串流影音等）都可以開關、上下移；放 App 的分類可以改成一排左右捲動（可循環、可顯示第幾個）、調整每排 App 數（卡片大小）與排序方式
- **頂端狀態列**：時間、日期、網路、藍牙、全部 App、設定齒輪。可以調整位置、顯示內容、12／24 小時制、只在選到時出現、背景形狀與顏色（含色盤）
- **App 卡片**：統一用 App 圖示做成 16:9 滿版卡片，可以在卡片下面顯示名稱
- **App 選單**：在 App 上長按（或按遙控器選單鍵）：加入／移除常用、往左右移（手動排序時）、移到其他分類、App 資訊、解除安裝（電視內建的 App：更新過的是「解除安裝更新」，沒更新過的是「停用」，打開系統的 App 資訊頁停用；系統不讓停用的，例如電視的設定，沒有這一項）
- **外觀**：背景顏色（預設純黑，可選預設色或在色盤上自己調）、淺色／深色（可跟著電視設定）、文字／圖示／選取顏色、選到時放大與節目卡片放大比例、選取光暈、選取外框、開啟 App 與面板滑入的轉場動畫、換背景顏色時的漸變（電視關掉動畫時看不到，設定頁會提示）
- **待完成的設定**：設為預設桌面、允許讀取電視節目資料，第一次打開桌面時如果還沒做完會自動出現，之後在設定裡也找得到（都完成後就不顯示）
- **開機自動開 App**：電視開機後自動打開上次開的 App 或指定的 App（每次開機只開一次）
- **螢幕保護程式**：桌面閒置一段時間後顯示時鐘、「繼續觀看」與推薦的節目海報輪播，或純黑畫面，可調亮度；時鐘會定時換位置。也可以設成電視的系統螢幕保護程式（見下方「系統螢幕保護程式」）
- **定時與鬧鐘**：定時暫停播放（時間到暫停播放並回到桌面）、鬧鐘（每天或只響一次）
- **夜燈與調暗**：夜燈（畫面偏暖色，可一律開啟或依時段）、額外調暗（在電視最暗的亮度上再調暗）
- **按鍵音效**：在桌面裡移動、選取、返回時響，可選柔和、清脆（桌面自己合成的音效）或電視內建的音效，可調音量。只在這個桌面裡響；打開後，桌面裡不會再響電視的系統音效，同一個按鍵不會響兩次
- **備份與還原、用手機匯出／匯入**：每天自動備份（預設關，保留份數可選 3／7／14／30 份）、立即備份、從備份還原；用手機掃 QR Code 下載這台電視的設定檔，或把設定檔上傳到另一台電視（走區網的臨時網頁，不經過任何伺服器）
- **工具**：ADB 的開關狀態、連線指令與常用指令（允許顯示在其他 App 上層、設為系統螢幕保護程式等），列出電視上其他啟用中的桌面；重新啟動桌面；重設所有桌面設定（先自動備份）

介面目前只有正體中文。開發時的目標機型是小米電視 A2（Google TV／Android 11），但目前只在 Android 12 TV 模擬器上測試過，還沒在實機上驗證。

## 需求

- 電視：Android TV 8.0（API 26）以上
- 編譯：JDK 17 以上、Android SDK Platform 36（用 Android Studio 開啟專案時會提示安裝）

## 編譯

```bash
./gradlew assembleDebug
```

APK 在 `app/build/outputs/apk/debug/app-debug.apk`。也可以直接用 Android Studio 開啟專案資料夾。

## 安裝到電視

這一節的腳本（`build_and_install.sh`）需要 bash，只支援 macOS 與 Linux。

1. 在電視的開發人員選項開啟 USB 偵錯（網路偵錯），並記下電視的 IP。
2. 複製設定範例，填入電視的 IP：`cp tv.env.example tv.env`
3. 執行 `bash build_and_install.sh`：編譯、安裝並設為主畫面。第一次連線時，電視會詢問是否允許這台電腦偵錯。

原廠桌面或其他桌面如果會搶回主畫面，可以在 `tv.env` 的 `DISABLE_LAUNCHERS` 列出要停用的套件名。腳本用 `pm disable-user` 停用，之後可以用 `adb shell pm enable <套件名>` 恢復。

## 設定

按頂端狀態列的齒輪打開設定面板。狀態列關掉時，在任何 App 上長按（或按遙控器選單鍵），選「桌面設定」。

### 系統螢幕保護程式

Google TV 的設定裡沒有選螢幕保護程式的畫面，要用 ADB 指定，之後電視閒置時在其他 App 上也會顯示本桌面的螢幕保護畫面：

```bash
adb shell settings put secure screensaver_components tw.plaintv.launcher/.SaverDream
```

改之前可以先用 `adb shell settings get secure screensaver_components` 記下原本的值，想恢復時再用同一個指令設回去。

### 備份資料夾

備份放在 `Android/data/tw.plaintv.launcher/files/backups/`，解除安裝桌面時會一起刪掉。電腦上的設定檔也可以用 ADB 放進去，之後會出現在「備份與還原」的還原清單裡：

```bash
adb push plain-tv-settings.json /sdcard/Android/data/tw.plaintv.launcher/files/backups/
```

## 權限與隱私

| 權限 | 用途 |
|---|---|
| `INTERNET` | 下載「繼續觀看」的海報 |
| `ACCESS_NETWORK_STATE` | 狀態列顯示網路狀態 |
| `BLUETOOTH` | 狀態列顯示藍牙是否開啟 |
| `REQUEST_DELETE_PACKAGES` | App 選單的「解除安裝」「解除安裝更新」，打開系統的確認畫面 |
| `SYSTEM_ALERT_WINDOW` | 夜燈與額外調暗要蓋在所有畫面上；鬧鐘在其他 App 上跳出提醒。要在系統設定的「顯示在其他應用程式上層」手動允許 |
| `READ_TV_LISTINGS` | 讀取其他 App 的「繼續觀看」「推薦」節目與直播頻道，第一次使用時才詢問 |
| `READ_EPG_DATA` | 讀取 TV Provider 資料的一般權限 |

App 不收集、不上傳任何個人資料。對外連線只有下載「繼續觀看」的海報圖（海報網址由各 App 發布節目時提供）。

「用手機匯出／匯入」的分享畫面開著時，電視會在區網開一個臨時網頁（網址帶隨機碼，關掉畫面就停止），讓同一個網路裡的手機下載或上傳設定檔。設定檔內容是桌面的設定值與常用 App 的套件名，不含帳號或觀看紀錄。

## 授權

Copyright (C) 2026 Henry

本專案採用 GNU General Public License v3.0（GPL-3.0），全文見 [LICENSE](LICENSE)。

使用到的第三方素材（Material Icons、QR Code generator library、Gradle Wrapper）見 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 參與開發

編譯環境、程式規範、介面用詞與分支規則見 [CONTRIBUTING.md](CONTRIBUTING.md)；程式結構見 [ARCHITECTURE.md](ARCHITECTURE.md)，做過的設計決定見 [docs/adr/](docs/adr/)。
