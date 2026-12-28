const LANG_STORAGE_KEY = 'md_lang';

const DICT = {
  pt: {
    appName: 'MesaDigital Pro',
    loginSubtitle: 'Entregador, Cozinha KDS, Rede & Relatórios',
    emailLabel: 'E-mail',
    emailPlaceholder: 'voce@restaurante.com',
    passwordLabel: 'Senha',
    passwordPlaceholder: 'Sua senha',
    show: 'Ver',
    hide: 'Ocultar',
    signIn: 'Entrar',
    signingIn: 'Entrando...',
    serverSettings: 'Endereço do Servidor (opcional)',
    serverHint: 'Deixe em branco para usar este mesmo servidor. Útil ao hospedar a PWA na Vercel.',
    serverPlaceholder: 'https://seu-servidor.onrender.com',
    invalidCredentials: 'E-mail ou senha inválidos.',
    networkError: 'Sem conexão com o servidor.',
    offlineBanner: 'Você está offline — aguardando conexão para atualizar.',
    iosInstallHtml: 'No iPhone/iPad: toque em <strong>Compartilhar</strong> e depois em <strong>Adicionar à Tela de Início</strong>.',
    dismiss: 'Fechar',

    wsConnected: 'Ao vivo',
    wsReconnecting: 'Reconectando',
    wsOffline: 'Offline',
    refresh: 'Atualizar',
    logout: 'Sair',
    backToNetwork: 'Rede',
    loading: 'Carregando...',
    retry: 'Tentar novamente',

    tabReports: 'Relatórios',
    tabKitchen: 'Cozinha',
    tabCourier: 'Entregador',

    roleUnsupportedTitle: 'Perfil exclusivo do Tablet Android',
    roleUnsupportedBody: 'O perfil "{role}" opera nas telas de mesa, caixa ou Super-Admin no aplicativo Android. Use uma conta de Entregador, Cozinha, Garçom, Gerente, Admin ou Dono da Rede nesta PWA.',

    // Courier
    courierTitle: 'Painel do Entregador',
    previewCourier: 'Pré-visualizar entregador',
    noCourierLinked: 'Nenhum entregador vinculado',
    noCourierLinkedBody: 'Peça ao Admin/Gerente para vincular seu usuário em Delivery → Entregadores.',
    statusOnlineQueue: 'Online • Fila #{pos}',
    statusOnlineWaiting: 'Online na fila',
    statusOnRoute: 'Em rota ({count})',
    statusPendingSettle: 'Acerto pendente no Caixa ({count})',
    statusPaused: 'Em pausa',
    goOnline: 'Ficar Online',
    goPaused: 'Pausar',
    doneToday: 'Entregas hoje',
    queueLabel: 'Fila da vez',
    queueEmpty: 'Nenhum entregador livre na fila.',
    queueYou: 'Você',
    queueWaitMin: '{min} min',
    readyForPickup: 'Prontos para retirada',
    yourTurn: 'SUA VEZ',
    turnOf: 'Vez de {name}',
    pickUpOrder: 'Retirar Pedido',
    activeDeliveries: 'Minhas entregas ativas',
    pendingSettlementTitle: 'Aguardando acerto no Caixa',
    pendingSettlementBody: 'Entregue o valor/comprovante no Caixa para voltar à fila.',
    noActiveDeliveries: 'Nenhuma entrega em andamento',
    noActiveDeliveriesBody: 'Fique Online e aguarde o próximo pedido pronto na Cozinha.',
    statusLeftStore: 'Saiu para entrega',
    statusArrived: 'Na porta do cliente',
    maps: 'Maps',
    waze: 'Waze',
    whatsapp: 'WhatsApp',
    call: 'Ligar',
    whatsappDoorMsg: 'Olá {name}! Sou o entregador do pedido #{num} e acabei de chegar na porta.',
    arrivedDoor: 'Cheguei na Porta',
    confirmDelivered: 'Confirmar Entrega',
    payAlreadyPaid: 'JÁ PAGO — NÃO COBRAR',
    payCollectCash: 'COBRAR DINHEIRO • {amount}',
    payCollectCashChange: 'COBRAR DINHEIRO • {amount} (Troco: {change})',
    payBringCardMachine: 'LEVAR MAQUININHA ({method}) • {amount}',
    payCollectMethod: 'COBRAR {method} • {amount}',
    orderItems: 'Itens do pedido',
    orderPrefix: 'Pedido #{num}',
    subtotal: 'Subtotal',
    deliveryFee: 'Taxa',
    total: 'Total',
    noteLabel: 'Obs',
    originPrefix: 'Origem',
    offlineCachedBanner: 'Modo offline • Última rota salva às {time}',
    outboxPendingBanner: '{count} ação(ões) aguardando sinal — sincronizará automaticamente',
    syncNow: 'Sincronizar',
    syncing: 'Sincronizando...',
    queuedOfflineToast: 'Sem sinal — ação salva no aparelho e será enviada quando a internet voltar.',
    syncedOfflineToast: '{count} ação(ões) offline sincronizada(s)!',
    pendingSyncBadge: 'Aguardando sinal',
    onlineRequiredForPickup: 'Sem conexão — retirar pedido exige internet para manter a fila justa.',
    onlineRequiredForStatus: 'Sem conexão — alterar Online/Pausa exige internet.',

    // Kitchen KDS
    kdsTitle: 'Cozinha KDS',
    kdsSoundOn: 'Som ligado',
    kdsSoundOff: 'Som desligado',
    kdsFilterAll: 'Todos',
    kdsFilterPending: 'Pendentes',
    kdsFilterPreparing: 'Preparo',
    kdsFilterReady: 'Prontos',
    kdsColPending: 'Pendentes',
    kdsColPreparing: 'Em Preparo',
    kdsColReady: 'Prontos',
    kdsEmpty: 'Cozinha livre!',
    kdsEmptyBody: 'Novos pedidos aparecerão aqui automaticamente em tempo real.',
    kdsStartPrep: 'Iniciar Preparo',
    kdsMarkReady: 'Marcar Pronto',
    kdsMarkServed: 'Entregue / Retirado',
    kdsAwaitingCourier: 'Aguardando Entregador',
    kdsTypeMesa: 'Mesa {num}',
    kdsTypeDelivery: 'Delivery',
    kdsTypeTakeaway: 'Balcão / Viagem',
    kdsNewOrderToast: 'Novo pedido #{num} na cozinha!',

    // Network Owner
    netTitle: 'Painel da Rede',
    netSearchPlaceholder: 'Buscar filial por nome ou endereço...',
    netStoresActive: 'Filiais ativas',
    netSuspended: '{count} suspensa(s)',
    netOrders: 'Pedidos',
    netOpenOrders: '{count} em aberto',
    netCancelled: 'Cancelados',
    netTables: 'Mesas ocupadas',
    netRevenueTitle: 'Faturamento ({currency})',
    netAvgTicket: 'Ticket médio',
    netPaidOrders: '{count} pagos',
    netNoBranches: 'Nenhuma filial encontrada',
    netNoBranchesBody: 'Ajuste a busca ou fale com o Super-Admin para vincular lojas à sua rede.',
    netManageBranch: 'Gerenciar Filial →',
    netStatusActive: 'Ativa',
    netStatusSuspended: 'Suspensa',
    netModeTable: 'Mesa (Pós-pago)',
    netModeTotem: 'Totem (Pré-pago)',
    netRevenueCol: 'Faturamento',
    netOrdersCol: 'Pedidos',
    netTablesCol: 'Mesas',
    netTicketCol: 'Ticket',

    // Reports
    repTitle: 'Relatórios',
    repPeriodToday: 'Hoje',
    repPeriod7d: '7 dias',
    repPeriod30d: '30 dias',
    repPeriodPrevMonth: 'Mês ant.',
    repPeriodAll: 'Tudo',
    repTabSummary: 'Resumo',
    repTabProducts: 'Produtos',
    repTabTeam: 'Equipe & Op.',
    repTabCancelled: 'Cancelados',
    repNetRevenue: 'Faturamento Líquido',
    repGrossRevenue: 'Bruto',
    repTotalReceived: 'Total Recebido',
    repAvgTicket: 'Ticket Médio',
    repPaidOrders: '{count} pagos',
    repOpenOrders: '{count} pendentes',
    repDiscounts: 'Descontos',
    repTips: 'Gorjetas',
    repServiceFee: 'Taxa Serviço',
    repDeliveryFee: 'Taxa Entrega',
    repByPayment: 'Por forma de pagamento',
    repByChannel: 'Por canal',
    repTopProducts: 'Produtos mais vendidos',
    repByCategory: 'Por categoria',
    repTeamKitchen: 'Cozinha',
    repTeamWaiters: 'Atendentes',
    repTeamTill: 'Operadores do Caixa',
    repTeamCouriers: 'Entregadores',
    repAvgPrepTime: 'Tempo médio de preparo',
    repDeliveryOps: 'Operação Delivery',
    repReservations: 'Reservas',
    repFeedback: 'Avaliações',
    repCancelledTitle: 'Auditoria de Cancelamentos',
    repCancelledEmpty: 'Nenhum pedido cancelado no período.',
    repReason: 'Motivo',
    repBy: 'Por',
    repNoData: 'Sem dados neste período.',
    repLossTag: 'Perda / Evasão',

    // Payment methods
    payCash: 'Dinheiro',
    payCredit: 'Cartão Crédito',
    payDebit: 'Cartão Débito',
    payPix: 'PIX',
    payVoucher: 'Voucher',
    payOther: 'Outro',
    channelMesa: 'Mesa',
    channelDelivery: 'Delivery',
    channelBalcao: 'Balcão / Viagem',
  },
  en: {
    appName: 'MesaDigital Pro',
    loginSubtitle: 'Courier, Kitchen KDS, Network & Reports',
    emailLabel: 'Email',
    emailPlaceholder: 'you@restaurant.co.uk',
    passwordLabel: 'Password',
    passwordPlaceholder: 'Your password',
    show: 'Show',
    hide: 'Hide',
    signIn: 'Sign In',
    signingIn: 'Signing in...',
    serverSettings: 'Server Address (optional)',
    serverHint: 'Leave blank to use this server. Useful when hosting the PWA on Vercel.',
    serverPlaceholder: 'https://your-server.onrender.com',
    invalidCredentials: 'Invalid email or password.',
    networkError: 'Unable to reach server.',
    offlineBanner: 'You are offline — waiting for connection to sync.',
    iosInstallHtml: 'On iPhone/iPad: tap <strong>Share</strong> then <strong>Add to Home Screen</strong>.',
    dismiss: 'Close',

    wsConnected: 'Live',
    wsReconnecting: 'Reconnecting',
    wsOffline: 'Offline',
    refresh: 'Refresh',
    logout: 'Sign Out',
    backToNetwork: 'Network',
    loading: 'Loading...',
    retry: 'Try again',

    tabReports: 'Reports',
    tabKitchen: 'Kitchen',
    tabCourier: 'Courier',

    roleUnsupportedTitle: 'Android Tablet role only',
    roleUnsupportedBody: 'The "{role}" role runs on the Table, Till, or Super-Admin screens in the Android app. Please sign in with a Courier, Kitchen, Waiter, Manager, Admin, or Network Owner account.',

    // Courier
    courierTitle: 'Courier Dashboard',
    previewCourier: 'Preview courier',
    noCourierLinked: 'No courier profile linked',
    noCourierLinkedBody: 'Ask an Admin/Manager to link your account in Delivery → Couriers.',
    statusOnlineQueue: 'Online • Queue #{pos}',
    statusOnlineWaiting: 'Online in queue',
    statusOnRoute: 'On route ({count})',
    statusPendingSettle: 'Pending Till settlement ({count})',
    statusPaused: 'On pause',
    goOnline: 'Go Online',
    goPaused: 'Pause',
    doneToday: 'Delivered today',
    queueLabel: 'Dispatch queue',
    queueEmpty: 'No available couriers in the queue.',
    queueYou: 'You',
    queueWaitMin: '{min} min',
    readyForPickup: 'Ready for pickup',
    yourTurn: 'YOUR TURN',
    turnOf: "{name}'s turn",
    pickUpOrder: 'Pick Up Order',
    activeDeliveries: 'My active deliveries',
    pendingSettlementTitle: 'Pending Till settlement',
    pendingSettlementBody: 'Settle cash/receipt at the Till to rejoin the queue.',
    noActiveDeliveries: 'No active deliveries',
    noActiveDeliveriesBody: 'Go Online and wait for the next ready order from Kitchen.',
    statusLeftStore: 'Out for delivery',
    statusArrived: 'At the door',
    maps: 'Maps',
    waze: 'Waze',
    whatsapp: 'WhatsApp',
    call: 'Call',
    whatsappDoorMsg: "Hi {name}! I'm your courier for order #{num} and I've arrived at the door.",
    arrivedDoor: "I'm at the Door",
    confirmDelivered: 'Confirm Delivered',
    payAlreadyPaid: 'ALREADY PAID — DO NOT COLLECT',
    payCollectCash: 'COLLECT CASH • {amount}',
    payCollectCashChange: 'COLLECT CASH • {amount} (Change: {change})',
    payBringCardMachine: 'BRING CARD READER ({method}) • {amount}',
    payCollectMethod: 'COLLECT {method} • {amount}',
    orderItems: 'Order items',
    orderPrefix: 'Order #{num}',
    subtotal: 'Subtotal',
    deliveryFee: 'Delivery fee',
    total: 'Total',
    noteLabel: 'Note',
    originPrefix: 'Source',
    offlineCachedBanner: 'Offline mode • Cached route from {time}',
    outboxPendingBanner: '{count} offline action(s) queued — will sync automatically',
    syncNow: 'Sync now',
    syncing: 'Syncing...',
    queuedOfflineToast: 'No signal — saved offline and will sync when back online.',
    syncedOfflineToast: '{count} offline action(s) synced!',
    pendingSyncBadge: 'Pending sync',
    onlineRequiredForPickup: 'Offline — collecting an order requires internet to keep the queue fair.',
    onlineRequiredForStatus: 'Offline — changing Online/Paused requires internet.',

    // Kitchen KDS
    kdsTitle: 'Kitchen KDS',
    kdsSoundOn: 'Sound on',
    kdsSoundOff: 'Sound off',
    kdsFilterAll: 'All',
    kdsFilterPending: 'Pending',
    kdsFilterPreparing: 'Preparing',
    kdsFilterReady: 'Ready',
    kdsColPending: 'Pending',
    kdsColPreparing: 'Preparing',
    kdsColReady: 'Ready',
    kdsEmpty: 'Kitchen is clear!',
    kdsEmptyBody: 'New orders will appear here automatically in real time.',
    kdsStartPrep: 'Start Preparing',
    kdsMarkReady: 'Mark Ready',
    kdsMarkServed: 'Served / Collected',
    kdsAwaitingCourier: 'Awaiting Courier',
    kdsTypeMesa: 'Table {num}',
    kdsTypeDelivery: 'Delivery',
    kdsTypeTakeaway: 'Counter / Takeaway',
    kdsNewOrderToast: 'New order #{num} in Kitchen!',

    // Network Owner
    netTitle: 'Network Dashboard',
    netSearchPlaceholder: 'Search branch by name or address...',
    netStoresActive: 'Active branches',
    netSuspended: '{count} suspended',
    netOrders: 'Orders',
    netOpenOrders: '{count} open',
    netCancelled: 'Cancelled',
    netTables: 'Occupied tables',
    netRevenueTitle: 'Revenue ({currency})',
    netAvgTicket: 'Avg. ticket',
    netPaidOrders: '{count} paid',
    netNoBranches: 'No branches found',
    netNoBranchesBody: 'Adjust your search or ask Super-Admin to link branches to your network.',
    netManageBranch: 'Manage Branch →',
    netStatusActive: 'Active',
    netStatusSuspended: 'Suspended',
    netModeTable: 'Table (Pay Later)',
    netModeTotem: 'Kiosk (Pay First)',
    netRevenueCol: 'Revenue',
    netOrdersCol: 'Orders',
    netTablesCol: 'Tables',
    netTicketCol: 'Avg. ticket',

    // Reports
    repTitle: 'Reports',
    repPeriodToday: 'Today',
    repPeriod7d: '7 days',
    repPeriod30d: '30 days',
    repPeriodPrevMonth: 'Last mo.',
    repPeriodAll: 'All time',
    repTabSummary: 'Summary',
    repTabProducts: 'Products',
    repTabTeam: 'Staff & Ops',
    repTabCancelled: 'Cancelled',
    repNetRevenue: 'Net Revenue',
    repGrossRevenue: 'Gross',
    repTotalReceived: 'Total Collected',
    repAvgTicket: 'Avg. Ticket',
    repPaidOrders: '{count} paid',
    repOpenOrders: '{count} pending',
    repDiscounts: 'Discounts',
    repTips: 'Tips',
    repServiceFee: 'Service Charge',
    repDeliveryFee: 'Delivery Fee',
    repByPayment: 'By payment method',
    repByChannel: 'By channel',
    repTopProducts: 'Top-selling products',
    repByCategory: 'By category',
    repTeamKitchen: 'Kitchen',
    repTeamWaiters: 'Waiters / Staff',
    repTeamTill: 'Till Operators',
    repTeamCouriers: 'Couriers',
    repAvgPrepTime: 'Avg. prep time',
    repDeliveryOps: 'Delivery Operations',
    repReservations: 'Bookings',
    repFeedback: 'Feedback',
    repCancelledTitle: 'Cancelled Orders Audit',
    repCancelledEmpty: 'No cancelled orders in this period.',
    repReason: 'Reason',
    repBy: 'By',
    repNoData: 'No data for this period.',
    repLossTag: 'Loss / Walkout',

    // Payment methods
    payCash: 'Cash',
    payCredit: 'Credit Card',
    payDebit: 'Debit Card',
    payPix: 'PIX',
    payVoucher: 'Voucher',
    payOther: 'Other',
    channelMesa: 'Table',
    channelDelivery: 'Delivery',
    channelBalcao: 'Counter / Takeaway',
  },
};

let sessionLang = null;

export function normalizeLang(raw) {
  return String(raw || '').toLowerCase().startsWith('pt') ? 'pt' : 'en';
}

export function getDeviceLang() {
  const nav = (navigator.language || 'en-GB').toLowerCase();
  return nav.startsWith('pt') ? 'pt' : 'en';
}

export function getLang() {
  if (sessionLang === 'pt' || sessionLang === 'en') return sessionLang;
  return getDeviceLang();
}

export function setSessionLang(lang) {
  const normalized = normalizeLang(lang);
  sessionLang = normalized;
  document.documentElement.lang = normalized === 'pt' ? 'pt-BR' : 'en-GB';
  try {
    localStorage.removeItem(LANG_STORAGE_KEY);
  } catch {
    // Ignore storage errors
  }
  return normalized;
}

export function clearSessionLang() {
  sessionLang = null;
  try {
    localStorage.removeItem(LANG_STORAGE_KEY);
  } catch {
    // Ignore storage errors
  }
  const device = getDeviceLang();
  document.documentElement.lang = device === 'pt' ? 'pt-BR' : 'en-GB';
  return device;
}

export function setLang(lang) {
  return setSessionLang(lang);
}

export function t(key, vars) {
  const lang = getLang();
  const table = DICT[lang] || DICT.en;
  let text = table[key] ?? DICT.en[key] ?? key;
  if (vars) {
    for (const [k, v] of Object.entries(vars)) {
      text = text.replaceAll(`{${k}}`, String(v ?? ''));
    }
  }
  return text;
}

export function formatMoney(value, currencyCode = 'GBP') {
  const code = String(currencyCode || 'GBP').toUpperCase();
  const locale = code === 'BRL' ? 'pt-BR' : 'en-GB';
  const num = Number.isFinite(Number(value)) ? Number(value) : 0;
  try {
    return new Intl.NumberFormat(locale, {
      style: 'currency',
      currency: code,
      minimumFractionDigits: 2,
      maximumFractionDigits: 2,
    }).format(num);
  } catch {
    const symbol = code === 'BRL' ? 'R$' : '£';
    return `${symbol} ${num.toFixed(2)}`;
  }
}

export function escapeHtml(raw) {
  return String(raw ?? '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

export function formatPaymentMethod(code) {
  const key = String(code || '').toLowerCase().trim();
  switch (key) {
    case 'dinheiro':
      return t('payCash');
    case 'credito':
    case 'cartao_credito':
      return t('payCredit');
    case 'debito':
    case 'cartao_debito':
      return t('payDebit');
    case 'pix':
    case 'pix_online':
      return t('payPix');
    case 'voucher':
      return t('payVoucher');
    default:
      return t('payOther');
  }
}

export function formatChannel(code) {
  const key = String(code || '').toLowerCase().trim();
  if (key === 'delivery') return t('channelDelivery');
  if (key === 'balcao' || key === 'retirada' || key === 'takeaway') return t('channelBalcao');
  return t('channelMesa');
}

export function formatRoleLabel(role) {
  const isPt = getLang() === 'pt';
  const map = isPt
    ? {
        admin: 'Admin',
        gerente: 'Gerente',
        cheff: 'Cozinha',
        garcom: 'Garçom',
        caixa: 'Caixa',
        mesa: 'Mesa',
        entregador: 'Entregador',
        admin_rede: 'Dono da Rede',
        super_admin: 'Super-Admin',
      }
    : {
        admin: 'Admin',
        gerente: 'Manager',
        cheff: 'Kitchen',
        garcom: 'Waiter',
        caixa: 'Till',
        mesa: 'Table',
        entregador: 'Courier',
        admin_rede: 'Network Owner',
        super_admin: 'Super-Admin',
      };
  return map[role] || role || '';
}

