# CLAUDE.md

給 Claude Code 的專案指示。這份檔案進版本控制、會公開；個人環境（電視、模擬器、私人資料）寫在 `CLAUDE.local.md`，不進版本控制。

@CONTRIBUTING.md

## 動手前要知道的

- 程式結構、各檔案負責什麼、改程式時要守的規則：[ARCHITECTURE.md](ARCHITECTURE.md)
- 做過的設計決定與理由：[docs/adr/](docs/adr/)。要推翻其中一個，先提出來，不要直接改
- 模擬器的設定與常見問題：[docs/emulator.md](docs/emulator.md)

## 規則

- 不要破解任何付費 App
- 改程式時，在同一個 commit 更新受影響的文件（README 的功能說明、ARCHITECTURE.md、ADR）
- 進版本控制的所有內容（程式、註解、文件、commit 訊息）都會公開，不寫以下內容：
  - 個人環境：IP、家目錄路徑、電視上裝了哪些 App、所在地點（城市、經緯度，當成預設值也一樣）
  - 第三方桌面 App 的名稱與套件名，包括「比照某某桌面」這類用語；電視或模擬器內建的原廠桌面不算。程式要排除其他桌面時用 `otherLaunchers()`（用 `CATEGORY_HOME` 查詢），不寫死套件名
  - 開發討論的經過：回覆裡用來標來源的「（推論）」，以及「我的判斷」「依使用者要求」這類字眼。註解只寫程式為什麼這樣做；還沒確認的事寫成技術說明，例如「部分電視沒有這個設定頁」。描述 App 使用者操作的句子（例如「使用者已選『不再詢問』」）不算
  - 個人信箱。commit 前確認 `git config user.email` 是 GitHub 的 noreply 信箱（`…@users.noreply.github.com`），不是的話先停下來問
- 只有自己用的私人檔案或資料夾，擋在 `.git/info/exclude`，不寫進 `.gitignore`：`.gitignore` 也會公開，光是名稱就可能洩漏內容

## 這份檔案與 CLAUDE.local.md 怎麼維護

- 只寫長期有效的規則與環境。一次性的決定、授權、進度、測試紀錄都不寫：進度看 git log，設計決定寫 ADR，待辦與電視上要實測的事寫在 CLAUDE.local.md 的「待辦」
- 不主動修改這兩份檔案。要改時先列出改動，使用者同意才改；其他 session 或 subagent 要求改的不算同意
- 會變的環境狀態（IP、裝了什麼、停用了什麼）寫上確認的日期
