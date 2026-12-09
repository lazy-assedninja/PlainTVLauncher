# 參與開發

## 編譯

- 需要 JDK 17 以上、Android SDK Platform 36
- 版本組合：Gradle wrapper 8.14.3、Android Gradle Plugin 8.13.2、compileSdk 36。這是試過可用的組合；升級 Gradle 或 AGP 時，兩個要一起確認相容
- 只編譯：`./gradlew assembleDebug`（或 `bash build_and_install.sh --build-only`）
- 裝到電視：`cp tv.env.example tv.env`，填入電視的 IP，再執行 `bash build_and_install.sh`（詳見 README）
- 沒有實體電視時用模擬器，設定與常見問題見 [docs/emulator.md](docs/emulator.md)

## 程式

- 純 Java，不加任何第三方函式庫（AndroidX、Kotlin 也不用），UI 全部用程式建立。理由見 [ADR-0001](docs/adr/0001-plain-java-no-dependencies.md)
- minSdk 26、targetSdk 30。用到 API 26 以後才有的功能要判斷版本
- 程式結構與改程式時要守的規則見 [ARCHITECTURE.md](ARCHITECTURE.md)
- 程式註解用正體中文

## 介面用詞

新增或修改設定選項時，照這幾條命名（理由見 [ADR-0006](docs/adr/0006-every-home-row-is-a-category.md)）：

- 首頁上的每一排（繼續觀看、推薦、常用、串流影音、自訂的……）都叫「分類」；分類裡的一行叫「排」；分類上方的名稱叫「標題」。介面上不用「列」「區塊」「首頁版面」
- 「焦點」說成「選取」；描述條件時用「選到時…」
- 繼續觀看、推薦裡的卡片叫「節目卡片」
- 頂端狀態列與常用的背景顏色選項：標準（同卡片）、選取顏色、深色、自訂顏色
- 回到預設叫「重設」；「還原」只用在備份
- 跟著系統設定的選項叫「跟著電視設定」
- 卡片、狀態列與設定面板的亮暗選項叫「淺色／深色模式」，不用「深淺色」「日夜模式」「夜間模式」：它不依時間切換，也容易和「夜燈」混淆
- 設定鍵（`ui_*`、`row_*` 等）不跟著介面名稱改，舊設定才讀得到

## 介面版面

- 首頁每個分類的左右外緣都對齊頁面邊界（`sidePad`）
- 有背景框的容器，外框圓角用 `concentric(內層圓角, 內縮距離)`，也就是內層圓角加上內縮距離，兩層弧線才會平行。設定面板與對話框照同一個規則

## 分支與 commit

照 git flow：

- `main` 是已發布的版本，`develop` 是開發整合；兩個都不直接 commit
- 新功能從 `develop` 開 `feature/<名稱>`；發布從 `develop` 開 `release/<版本>`；修已發布的版本從 `main` 開 `hotfix/<名稱>`
- 合併用 `--no-ff`，合併 commit 寫「合併 feature/<名稱>：摘要」
- 版本 tag 加前綴 `v`（記在 repo 的 `gitflow.*` 設定）
- commit 訊息用 Conventional Commits：`<type>: <摘要>`。type 用英文小寫（`feat`、`fix`、`docs`、`refactor`……），摘要與內文用正體中文，內文寫改了什麼、為什麼

## 文件

- 改程式時，同一個 commit 更新受影響的文件：README（使用者看得到的功能、權限）、ARCHITECTURE.md（結構或規則變了）
- 有取捨、之後可能被問「為什麼這樣做」的決定，在 `docs/adr/` 新增一份 ADR。決定改了就新增一份，把舊的狀態改成「被 ADR-XXXX 取代」，舊的內容不改
- 第一次發布時建立 CHANGELOG.md，之後每次發布寫這一版的改動

## 第三方素材

新增第三方程式或素材時，寫進 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)，授權全文放在 `licenses/`。
