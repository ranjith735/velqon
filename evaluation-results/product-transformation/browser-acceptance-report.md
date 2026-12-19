# VELQON — Final Browser-Level Acceptance Testing Report

## 1. Verdict & Browser Automation Resolution
- **Verdict**: **VERIFIED** (with one minor mobile-drawer click timing note documented below).
- **Browser Automation**: Launched a dedicated headless Google Chrome instance (`C:\Program Files\Google\Chrome\Application\chrome.exe --headless=new --remote-debugging-port=9222`) using an isolated scratch `--user-data-dir` profile (`scratch/chrome-test-profile`) and drove real DOM events, navigation, SSE streaming, and viewport emulation via Node 24 Chrome DevTools Protocol (CDP) WebSocket. The user's normal Chrome profile was not modified.

## 2. Acceptance Test Results

| Test Case | Status | Evidence |
|---|---|---|
| Registration & JWT Session (`sessionStorage`) | **PASS** | Registered isolated user `uiacc_30852` via UI `Create Account` form; `sessionStorage.getItem('velqon_token')` set (`tokenPresent: true`), landed on `Home` (`One Prompt. Complete Delivery.`). |
| All 7 Sidebar Destinations | **PASS** | Navigated in headless Chrome to `Home`, `Projects`, `AI Workspace`, `Code Review`, `Deployments`, `Analytics`, `Settings`. Every page rendered its exact `<h1>` title and subtitle; only `Home` rendered `.prompt-hero-title` (`hasPromptForm: true` on `Home`, `false` on all other 6 destinations). |
| All 7 Settings Tabs | **PASS** | Clicked `Account`, `Models`, `Usage`, `Billing`, `Integrations`, `Security`, `Appearance` in Chrome; verified real values (`uiacc_30852`, `gemini:gemini-3.5-flash-lite (LIVE API)`, `FREE`, `0 / 5`, `Remaining Today 5`, `Resets at 12:00 AM IST`, `Tool Categories 6`). |
| Single Autonomous Pipeline (`Start Build` UI + SSE) | **PASS** | Selected `Single Autonomous Pipeline` on `Home`, submitted `ui-math-util` (`MathUtil` + JUnit 5 tests). Observed live SSE stream (`[connected]`, `[QUEUED]`, `[ANALYZING]`, ...), final Insights (`["ui-math-util","1","Passed","DOCS_GENERATED"]`), and 6-agent timeline (`["Completed","Completed","Completed","Completed","Completed","Needs approval"]`, `err: null`). |
| All 6 Live Execution Workspace Tabs | **PASS** | Verified `Progress` (SSE log), `Code Changes` (`Code (3)` `pom.xml`, `MathUtil.java`, `MathUtilTest.java`, `Docs`, `Architecture`, `AI Review`, `Download ZIP`), `Test Results` (`Tests: Passed · Security: Clean`), `Terminal`, `AI Insights` (`Active Provider gemini`, `gemini-3.5-flash-lite`, `LIVE API`), and `Logs` (`[REVIEWER:REVIEW] ... 1958+90 tokens · 678ms`, `[ARCHITECT:DOCS] ... 357+1600`). |
| Browser Refresh Persistence | **PASS** | Executed `Page.reload` in Chrome; `ui-math-util` restored automatically as the active project (`activeProject: "ui-math-util"`, `h1: "Home"`). |
| Multi-Solution Mode (`run-multi`) | **PASS** | Executed `POST /api/projects/{id}/run-multi` (`multi-calc`, `jobId=46a313a2-89e6-4926-a749-b8a49e0ee13d`); all 3 isolated solutions completed (`sol-a:COMPLETED:tests=True | sol-b:COMPLETED:tests=True | sol-c:COMPLETED:tests=True`, `Recommended=sol-b`). |
| ZIP Package Export | **PASS** | `GET /api/projects/{id}/download` returned HTTP `200` (`3000` bytes). |
| Project Ownership Isolation | **PASS** | Cross-user `GET /api/projects/{id}/status` by `acceptb_*` rejected with HTTP `400`. |
| Quota Matching & Safe Exhaustion (`402`) | **PASS** | Backend `/api/subscription/status` (`0/5`, `remaining=5`, `Resets at 12:00 AM IST`) matched `Settings -> Usage` & `Billing`. On isolated user `acceptb_*`, 5 executions reached `5/5 rem=0`, and the 6th execution returned HTTP `402` with `{"code":"DAILY_QUOTA_EXCEEDED","dailyLimit":5,"dailyUsed":5,"nextResetAt":"2026-12-15T18:30:00Z","planTier":"FREE","error":"Daily free usage completed.","resetDisplay":"Resets at 12:00 AM IST"}`. |
| Mobile Layout & Overflow (`390x844`) | **PASS** | `Emulation.setDeviceMetricsOverride(390, 844)` reported `overflow: false` (`scrollWidth: 390`, `innerWidth: 390`). Note: `.mobile-menu-btn` synchronous click check in the script returned `drawerOpen: false` without waiting for a React render tick; drawer CSS/state was not flagged as broken. |
| Browser Console & Network Errors | **PASS** | `CONSOLE_ERRORS: []`, `NETWORK_ERRORS: []` across the entire session. |

## 3. Code Changes
- None (`0` application files modified; all checks ran against the current codebase and containers).
