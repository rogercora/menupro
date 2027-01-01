# Item 16 — Relatórios `Data X → Data Y` + Redesign Dashboard Admin Financeiro

## Objetivo
Dar ao **Admin** (e ao **Gerente** quando o módulo `relatorios` estiver liberado pelo Admin) visibilidade financeira imediata ao abrir o painel — com KPIs de faturamento, comparativo vs período anterior e gráficos escuros modernos sem roxo — além de busca livre `Data X → Data Y`, comparativo automático e exportação CSV / impressão térmica em **Relatórios** (Android + PWA `/app`) e no **Painel da Rede**.

## Arquivos Impactados
- **Backend:**
  - `server/src/main/kotlin/com/menupro/server/routes/RelatoriosLogic.kt` *(novo)*: cálculo puro de janelas de data (`hoje`, `7d`, `30d`, `mes_atual`, `mes_anterior`, `todos`, `custom` `Data X → Data Y`), janela comparativa equivalente, preenchimento contínuo de dias, deltas percentuais e gerador CSV UTF-8.
  - `server/src/main/kotlin/com/menupro/server/routes/RelatoriosRoutes.kt`: `GET /api/relatorios/completo` com `dataInicio`/`dataFim`, `comparativo`, indicadores auxiliares separados (`hospitality`, `estoque`), `GET /api/relatorios/dashboard` (1 chamada para Admin/Manager) e `GET /api/relatorios/export-csv`.
  - `server/src/main/kotlin/com/menupro/server/routes/NetworkOwnerRoutes.kt`: suporte a `mes_atual`, `mes_anterior` e `dataInicio`/`dataFim` em `GET /api/rede/overview`.
  - `server/src/test/kotlin/com/menupro/server/RelatoriosLogicTest.kt` *(novo)*: testes unitários para `Data X → Data Y`, inversão inválida, comparação equivalente e geração CSV.
- **Android:**
  - `app/src/main/java/com/menupro/mesadigital/network/ApiClient.kt`: DTOs atualizados (`RelatorioComparativoApi`, `AdminFinancialDashboardApi`, novos campos de `RelatorioResumoApi`) + `getFinancialDashboard`, `getCompleteReport(..., dataInicio, dataFim)`, `exportReportCsv(...)`, `getNetworkOverview(..., dataInicio, dataFim)`.
  - `app/src/main/java/com/menupro/mesadigital/ui/components/FinancialCharts.kt` *(novo)*: componentes gráficos escuros (barras verticais em cápsula com trilha escura, spline/área suave multi-série, anel radial concêntrico de participação, gauge pontilhado de saúde de pedidos e barras horizontais com degradê sem roxo).
  - `app/src/main/java/com/menupro/mesadigital/ui/admin/AdminScreen.kt`: bloco financeiro executivo + gráficos no topo, remoção de cores roxas nos cards, cards operacionais/admin abaixo.
  - `app/src/main/java/com/menupro/mesadigital/ui/manager/ManagerScreen.kt` & `ManagerViewModel.kt`: bloco financeiro e gráficos condicionados estritamente a `appLocale.isUserModuleEnabled("relatorios")`.
  - `app/src/main/java/com/menupro/mesadigital/ui/admin/ReportsScreen.kt`: atalhos rápidos + seletor nativo `De [Data X] até [Data Y]`, badge de comparativo, novos gráficos visuais, botão exportar CSV (Share/Arquivo) e impressão X/Z.
  - `app/src/main/java/com/menupro/mesadigital/ui/network/NetworkOwnerScreen.kt` *(se aplicável)*: suporte aos novos filtros de data no painel da rede.
- **PWA (`/app`):**
  - `server/src/main/resources/pwa/js/api.js`, `i18n.js`, `css/app.css`, `sw.js`: novos endpoints, traduções PT/EN, estilos dos gráficos SVG/CSS escuros sem roxo e bump de cache.
  - `server/src/main/resources/pwa/js/views/reports.js` & `network.js`: seletor `Data X → Data Y`, comparativo automático, gráficos SVG modernos (barras cápsula, spline, anel radial) e botão download CSV.

## Verificação
1. `./server/gradlew -p server test compileKotlin --no-daemon`
2. `./gradlew testDebugUnitTest assembleDebug --no-daemon`
3. `node --check` em todos os JS modificados em `server/src/main/resources/pwa/js/`.

