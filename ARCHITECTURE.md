# 架構

給要改程式的人一張地圖：程式分成哪幾塊、各自負責什麼、改的時候要守哪些規則。細節看程式碼與註解。

## 鳥瞰

- 整個桌面是一個 Android TV 的 HOME Activity（`MainActivity`）。首頁、設定面板、對話框都畫在同一個根 `FrameLayout` 上，不用 XML 版面、Fragment 或系統 Dialog
- 所有設定存在一個 SharedPreferences，用前綴分組（見「設定鍵」）
- 首頁的資料來源：
  - `PackageManager`：App
  - `TvContract`：繼續觀看、推薦、直播頻道
  - `TvInputManager`：輸入來源
- 桌面不在前景時也要做的事（定時暫停、鬧鐘、夜燈）由 `AlarmManager` 排程，`Timers.Receiver` 處理
- 沒有後端伺服器。對外連線只有下載海報；「用手機匯出／匯入」時在區網開臨時網頁

## 程式地圖

`app/src/main/java/tw/plaintv/launcher/`：

| 檔案 | 負責 |
|---|---|
| `MainActivity.java` | 首頁的各個分類、App 卡片、頂端狀態列，以及所有設定頁的內容（`*Page()` 方法）。App 的自動分類、解除安裝後的清理、開機自動開 App、重設所有設定也在這裡 |
| `Overlay.java` | 右側面板與置中對話框：頁面堆疊、換頁動畫、返回鍵（回到上一頁原本的捲動位置與選取的列）、關閉後把焦點還給原本的元件。設定頁用 `Overlay.Page` 描述 |
| `ColorPicker.java` | 色盤對話框：預設色、飽和度／亮度色圖、色相條，遙控器可以操作 |
| `Saver.java`、`SaverDream.java` | 螢幕保護畫面；`SaverDream` 讓電視的系統螢幕保護程式也顯示同一個畫面 |
| `Timers.java` | 定時暫停播放、鬧鐘、夜燈、額外調暗 |
| `KeySounds.java` | 按鍵音效（程式合成的音效或電視內建音效） |
| `Backup.java` | 設定檔的 JSON 格式、備份資料夾、自動備份與還原 |
| `ShareServer.java` | 「用手機匯出／匯入」的臨時網頁伺服器 |

`app/src/main/java/io/nayuki/qrcodegen/`：第三方的 QR Code 產生器，原樣放入、沒有修改（MIT，見 THIRD_PARTY_NOTICES.md）。

### 幾個不容易從程式看出來的做法

- **自動分類**：先比對已知套件名清單（`STREAM`、`MUSIC`），其次看 `ApplicationInfo.category`，其餘歸「電視與工具」；`HIDDEN` 清單裡的 App（工廠測試程式、語音助理、設定精靈）和這台電視上其他啟用中的桌面（`otherLaunchers()`，執行時偵測）不放在首頁。使用者移過的 App 記在 `app_rows`，其餘每次即時算，新裝的 App 會自己進對應的分類
- **開機自動開 App**：不用開機廣播。桌面 `onResume` 時比對 `Settings.Global.BOOT_COUNT` 和記下的 `auto_boot`，每次開機只開一次，而且只在開機後 10 分鐘內
- **App 選單的移除項目**（`removeKind()`）：照 Android TV 設定的 App 資訊頁按鈕決定。自己裝的 App 放「解除安裝」，電視內建且更新過的放「解除安裝更新」（兩個都開系統的 `ACTION_DELETE`）；內建沒更新過的系統不讓解除安裝，改放「停用」，打開系統的 App 資訊（桌面沒有權限直接停用別的 App）；和系統同簽章的 App 與桌面都不放（`canDisable()`）
- **選取光暈**：卡片有 `clipToOutline`，畫在 foreground 的光暈會被切掉，所以用選取顏色的環境陰影做（`values-v28` 的主題把 `ambientShadowAlpha` 調到 1）；Android 8 沒有光暈

## 設定鍵

| 前綴或鍵 | 內容 |
|---|---|
| `ui_*` | 背景顏色、淺色／深色模式、文字與圖示顏色、選取效果、動畫 |
| `sb_*` | 頂端狀態列 |
| `cw_*`、`rc_*` | 繼續觀看、推薦（兩個共用 `MediaRow` 的同一組選項） |
| `fav_*`、`favorites` | 常用的設定、常用裡的 App |
| `rows`、`rows_del`、`rows_seq` | 分類的順序、刪掉的內建分類、自訂分類的流水號 |
| `row_<分類>_*` | 各 App 分類的設定（`_order` 是手動排序） |
| `app_rows` | 使用者移過的 App 在哪個分類 |
| `lt_show`、`lt_name`、`in_show`、`in_name` | 直播電視、輸入來源：是否顯示、是否顯示標題 |
| `tm_*`、`ss_*`、`ks_*`、`bk_*`、`auto_*` | 定時與夜燈、螢幕保護程式、按鍵音效、備份、開機自動開 App |
| `last_used`、`setup_seen`、`epg_asked` | 最近從桌面開的 App、「待完成的設定」是否自動打開過、是否要求過讀取電視節目資料的權限 |

## 改程式時要守的規則

- **新增設定鍵時，檢查三個地方**：
  - 這是不是這台電視自己的狀態？是的話加進 `Backup.LOCAL`（不放進設定檔、還原時保留原本的值）
  - 「重設所有桌面設定」要不要保留它（`MainActivity.resetAll`，目前只留 `auto_boot`、`bk_last_auto`）
  - 值裡有 App 的套件名時，解除安裝要清掉（`MainActivity.forgetApp`）
- **選到時會放大的卡片**，所有祖先都要 `setClipChildren(false)`；`HorizontalScrollView` 預設會把內層裁在自己的範圍內，要另外關
- **動畫一律用 `ValueAnimator`／`ViewPropertyAnimator`**，才會跟著電視的動畫縮放設定（[ADR-0004](docs/adr/0004-animations-follow-system-scale.md)）
- **有還沒存的內容的頁**（例如「新增分類」）用 `Overlay.Page.onBack` 攔返回鍵，改過才先問要不要放棄；這種頁裡程式自己要回上一頁時呼叫 `Overlay.pop()`，呼叫 `back()` 會又被攔下來（[ADR-0007](docs/adr/0007-new-category-needs-save.md)）
- **放 App 的分類的設定頁和「新增分類」頁共用 `appRowPage(id, draft)`**：分類新增選項時，讀寫要經過 `rowB`／`rowI`／`rowSet`／`rowFlip(draft, …)`，並在 `RowDraft.DEFAULTS` 加上鍵和預設值，新增頁才會跟著有、儲存時才會寫進去
- **面板開著時**，首頁設 `FOCUS_BLOCK_DESCENDANTS`；可以點的容器（面板、對話框、遮罩）都 `setFocusable(false)`，否則方向鍵會停在容器本身
- **分享伺服器只在分享畫面開著時執行**：對話框不論怎麼關（返回、HOME、被其他對話框取代、`onStop`）都要停掉（`Overlay` 的 `onDialogGone`）
- **按鍵音效開著時，桌面裡不響電視的系統音效**：沒被元件處理的方向鍵由 `moveFocusQuietly` 自己移動焦點（照抄系統的找法），選到的元件關掉系統點擊音（`quietClick`）。新增自己處理方向鍵或自己呼叫 `performClick` 的元件時，要確認不會又響系統音效
- **顏色不寫死**：卡片的底色 `surface`／`raised` 由背景顏色算；文字用 `fg(底色)` 依底色亮度自動選白字或深色字

## 外部資料的限制

- 讀其他 App 的繼續觀看、推薦、直播頻道，要執行時權限 `READ_TV_LISTINGS`（`READ_EPG_DATA` 只能讀自己的）
- `TvContract` 的 Watch Next 與預覽節目查詢不能帶 selection，篩選和排序在程式裡做
- 頻道的 `browsable` 只有系統桌面能改，所以推薦只篩節目的 `browsable`，不看頻道的
- 電視上沒有系統的檔案選擇器，設定檔改用手機網頁與備份資料夾傳（[ADR-0005](docs/adr/0005-settings-file-via-phone.md)）
- 有些 App 的海報網址是 http，targetSdk 30 預設會擋，所以 manifest 開了 `usesCleartextTraffic`
