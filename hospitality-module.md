# Hospitality & Corporate Catering B2B Module

## Goal
Implement an end-to-end B2B Hospitality & Corporate Catering module (store module `hospitality`) supporting public quote requests & approvals via Web/PWA, recurring B2B Cost Centre clients, packages & extras with UK 14 allergens, Head Chef prep notes, and a KDS-style Hospitality Execution & Equipment Collection board on Android and Staff PWA.

## Tasks
- [x] Task 1: Add `"hospitality"` module key & defaults in `ModuleGuard.kt`, `CargosRoutes.kt`, `AppLocale.kt`, `SuperAdminScreen.kt`, `UsersManagementScreen.kt` → Verify: module toggles & role assignment compile cleanly.
- [x] Task 2: Add DB tables (`hospitality_configuracoes`, `hospitality_clientes`, `hospitality_pacotes`, `hospitality_eventos`, `hospitality_evento_itens`, `hospitality_mensagens`) + RLS in `DatabaseFactory.kt` and `HospitalityTables.kt` → Verify: server starts cleanly and creates tables + RLS.
- [x] Task 3: Implement backend `HospitalityRoutes.kt` (public storefront/tracking/approval API + internal staff/manager/kitchen-prep CRUD, lead-time enforcement, WS notifications) & register in `Routing.kt` → Verify: unit tests in `HospitalityLogicTest.kt` + `./server/gradlew test compileKotlin`.
- [x] Task 4: Build Customer Public Web/PWA portal (`/hospitality/{slug}`, `/hospitality/track/{token}`) with packages/extras, lead-time calendar, allergens/dietary notes, quote tracking, chat & 1-click approval → Verify: HTML/JS syntax check (`node --check`).
- [x] Task 5: Update Staff PWA (`/app/`) with Hospitality Execution tab & Kitchen Prep visibility → Verify: `node --check` passes on all PWA scripts.
- [x] Task 6: Build Android Hospitality (`HospitalityScreen.kt`, `HospitalityViewModel.kt`, API models/endpoints) + wire Kitchen Prep in `KitchenScreen.kt`, `AdminScreen.kt`, `ManagerScreen.kt`, `StaffWorkspaceScreen.kt`, `NavHost.kt` → Verify: `./gradlew testDebugUnitTest assembleDebug`.
- [x] Task 7: Update `TASK.md` (Item 14 marked implemented) and run full verification suite → Verify: server + Android tests & builds pass.

## Done When
- [x] All server unit tests & compilation pass (`./server/gradlew -p server test compileKotlin --no-daemon`).
- [x] Public client portal, quote approval, staff KDS execution board, return equipment checklist, and kitchen prep notes work end-to-end.
- [x] Android debug APK + unit tests pass (`./gradlew testDebugUnitTest assembleDebug --no-daemon`).
