# Plan: Multi-Product Delivery & Gemini Invoice AI Receiving

## Goal
Replace one-by-one delivery entry with multi-select product picking and optional Gemini Vision invoice scanning (Camera + Gallery, up to 4 pages), keeping every AI-extracted line, unmatched product creation, and optional purchase-cost update strictly gated behind user approval.

## Architecture Decisions
- **AI Engine:** Reuse `EstoqueVisionService.callGemini` (`GEMINI_API_KEY`, 4-model fallback, max 4 photos x 4 MB) — no new dependencies or storage bucket uploads needed.
- **Permission & Zone Isolation:** `POST /api/estoque/recebimentos/analisar-nota` enforces `requireStockOperationalAccess()` and filters product candidates to `caller.canAccessZone(...)`. Unit cost suggestions (`suggestedUnitCost`) and optional product cost updates are returned/applied **only** when `caller.canPurchase`.
- **Approval Gate:** AI never saves a delivery or creates a product automatically. Matched items populate editable `DeliveryDraftLine` rows; unmatched invoice lines render in a separate review card with **Link to Existing**, **Quick-Create Product**, or **Ignore**.

---

## Tasks

### Task 1 — Backend Invoice AI Endpoint & Cost Update Support
- **Files:** `server/src/main/kotlin/com/menupro/server/services/EstoqueVisionService.kt`, `server/src/main/kotlin/com/menupro/server/routes/EstoqueRoutes.kt`
- Add `analyzeInvoicePhotos(photos, supplierCandidates, productCandidates, canPurchase)` returning:
  - `matchedSupplierId`, `supplierName`, `notaEntrega`, `dataEntrega`, `temperaturaC`, `warnings`,
  - `matchedLines[]` (`produtoId`, `quantidade`, `modoUnidade`, `dataValidade`, `lote`, `condicao`, `unitPrice`, `confidence`),
  - `unmatchedLines[]` (`rawName`, `quantidade`, `unitLabel`, `dataValidade`, `lote`, `unitPrice`).
- Extend `EstoqueRoutes.kt`:
  - Add `POST /api/estoque/recebimentos/analisar-nota` (`AnalyzeInvoiceRequest` -> `AnalyzeInvoiceResultDTO`).
  - Add optional `atualizarCusto: Double? = null` on `ReceiveDeliveryItemRequest`; apply update to `EstoqueProdutos.custoUnidadePedido` inside `POST /recebimentos` **only** when `caller.canPurchase` and `atualizarCusto > 0`.
- **Verify:** `./server/gradlew -p server test compileKotlin --no-daemon` (including new unit tests for invoice JSON parsing, fallback/matching, and permission-gated cost updates).

### Task 2 — Android Camera Capture Infrastructure (`FileProvider`)
- **Files:** `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/file_paths.xml`, `app/src/main/java/com/menupro/mesadigital/ui/components/CameraCaptureSupport.kt`
- Add `<uses-permission android:name="android.permission.CAMERA" />` (`required="false"`) and `<provider android:name="androidx.core.content.FileProvider" ...>` with `cache-path` in `file_paths.xml`.
- Create reusable `rememberCameraLauncher` helper (handles `Manifest.permission.CAMERA` runtime request + `TakePicture()` temp URI + graceful error callback if no camera app/emulator issue) so both Count AI and Delivery Invoice AI share one clean helper.
- **Verify:** Android unit build passes and camera launcher gracefully surfaces inline error if denied/unavailable without closing dialog.

### Task 3 — Android Network DTOs & ViewModel Invoice AI State
- **Files:** `app/src/main/java/com/menupro/mesadigital/network/ApiClient.kt`, `app/src/main/java/com/menupro/mesadigital/ui/admin/StockManagementViewModel.kt`
- Add `AnalyzeInvoiceBody`, `AnalyzeInvoiceResponseApi`, `MatchedInvoiceLineApi`, `UnmatchedInvoiceLineApi`, and optional `atualizarCusto` on `ReceiveDeliveryItemBody` + `ApiClient.analyzeInvoicePhotos(...)`.
- Extend `StockManagementViewModel` with invoice photo staging (`invoicePhotos`, up to 4 via shared `compressUriToBase64`), `isAnalyzingInvoice`, `invoiceAnalysisResult`, `clearInvoiceAnalysis()`, and `quickCreateProductForInvoice(...)` (keeps `StockDeliveryDialog` open on error via `dialogError`).
- **Verify:** Compiles cleanly; API errors populate `dialogError` instead of dismissing `StockDeliveryDialog`.

### Task 4 — Android `StockDeliveryDialog` Multi-Select & Invoice Review UI
- **Files:** `app/src/main/java/com/menupro/mesadigital/ui/admin/StockSetupDialogs.kt`, `app/src/main/java/com/menupro/mesadigital/ui/admin/StockManagementScreen.kt`
- **Multi-Product Manual Picker:** Replace single per-line dropdown bottleneck with a searchable **Add Products (Multi-Select)** panel with checkboxes + `+ Add N Selected` button, plus quick `Clear` / per-row `-` removal.
- **AI Invoice Card (Top of Modal):**
  - `📷 Camera` + `🖼️ Gallery` buttons (max 4 thumbnails with `x` remove) + `✨ Read Invoice with AI` button.
  - Pre-fills matched supplier, delivery note number, optional temperature, and editable product rows.
  - Renders **Unmatched Invoice Items** section (`Review Required`): each item has **Link to Existing** (searchable product picker), **Quick-Create Product** (inline zone + unit + optional price confirmation), or **Ignore** (always requiring user action before submission).
  - If `canPurchase`, shows opt-in checkbox per matched line when invoice price differs from `custoUnidadePedido` (`Update cost £X -> £Y`).
- Keep MesaDigital dark theme & zero purple/violet accents.
- **Verify:** Manual multi-select + AI pre-fill + unmatched item resolution all edit cleanly and submit a single batch `POST /api/estoque/recebimentos`.

### Task 5 — Staff PWA (`/app`) Multi-Select & Invoice AI Parity
- **Files:** `server/src/main/resources/pwa/js/api.js`, `server/src/main/resources/pwa/js/views/stock.js`, `server/src/main/resources/pwa/js/i18n.js`
- Add `analyzeStockInvoice(payload)` in `api.js`.
- Upgrade `#stk-delivery-form` in `stock.js` with searchable multi-select checkboxes (`Add Selected`) + camera/gallery `<input type="file" accept="image/*" capture="environment" multiple>` photo strip + AI review & unmatched resolution block (`pt-BR` & `en-GB` strings).
- **Verify:** `node --check server/src/main/resources/pwa/js/api.js server/src/main/resources/pwa/js/views/stock.js server/src/main/resources/pwa/js/i18n.js`.

### Task 6 — End-to-End Verification
- **Server:** `./server/gradlew -p server test compileKotlin --no-daemon`
- **PWA syntax:** `node --check` on modified JS files.
- **Android:** `./gradlew testDebugUnitTest installDebug --no-daemon` on connected emulator (`emulator-5554`), launch app, and test:
  1. Multi-select adding 3+ products manually in one delivery.
  2. Invoice photo upload / camera capture -> AI pre-fill -> unmatched line Link/Create/Ignore review -> single batch delivery save.
  3. Non-`compras` stock user cannot see or apply unit-cost updates.

