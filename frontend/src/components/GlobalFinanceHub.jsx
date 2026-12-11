import { useState, useEffect, useCallback } from "react";
import { API_BASE } from "../config/api";
import {
  SUPPORTED_CURRENCIES,
  formatMoney,
  formatCompactMoney,
  getCurrencyMeta,
} from "../utils/currency";

const COUNTRIES = [
  "India",
  "United States",
  "United Kingdom",
  "Germany",
  "France",
  "United Arab Emirates",
  "Canada",
  "Australia",
  "Singapore",
  "Japan",
  "Saudi Arabia",
];

const SUB_TABS = [
  { id: "overview", label: "🌍 Global Finance Dashboard" },
  { id: "converter", label: "💱 Currency Converter" },
  { id: "planner", label: "🎯 Intl Revenue Planner" },
  { id: "rates", label: "📡 Exchange Rate Monitor" },
  { id: "risk", label: "⚠️ Currency Risk Simulator" },
  { id: "countries", label: "📊 Country Comparison" },
  { id: "reports", label: "📑 Multi-Currency Reports" },
];

export default function GlobalFinanceHub({
  businessId,
  business,
  currentUser,
  token,
  authFetch,
  onBusinessConfigUpdated,
  flashMessage,
}) {
  const [subTab, setSubTab] = useState("overview");
  const [displayMode, setDisplayMode] = useState("CONSOLIDATED"); // CONSOLIDATED | ORIGINAL
  const [loading, setLoading] = useState(false);
  const [fxError, setFxError] = useState(null);

  const [currencies, setCurrencies] = useState(SUPPORTED_CURRENCIES);
  const [dashboard, setDashboard] = useState(null);
  const [overrideDashCurrency, setOverrideDashCurrency] = useState("");
  const [transactions, setTransactions] = useState([]);
  const [targets, setTargets] = useState([]);
  const [exposures, setExposures] = useState([]);
  const [riskScenarios, setRiskScenarios] = useState([]);
  const [reports, setReports] = useState(null);

  // Rate monitor & converter state
  const [matrixBase, setMatrixBase] = useState("USD");
  const [rateMatrix, setRateMatrix] = useState(null);
  const [convForm, setConvForm] = useState({
    amount: "10000",
    from: "USD",
    to: "INR",
    date: "",
  });
  const [convResult, setConvResult] = useState(null);
  const [recentConversions, setRecentConversions] = useState([]);

  // Admin override form
  const [overrideForm, setOverrideForm] = useState({
    baseCurrency: "USD",
    targetCurrency: "INR",
    rate: "",
    rateDate: new Date().toISOString().slice(0, 10),
    reason: "Treasury desk forward curve benchmark",
  });
  const [newCurrencyForm, setNewCurrencyForm] = useState({
    code: "",
    name: "",
    symbol: "",
    decimalPlaces: 2,
    locale: "en-US",
  });

  // Business currency config form
  const [configForm, setConfigForm] = useState({
    country: business?.country || "India",
    primaryOperatingCurrency: business?.primaryOperatingCurrency || "INR",
    reportingCurrency: business?.reportingCurrency || "INR",
    supportedCurrencies: business?.supportedCurrencies || "INR,USD,EUR,GBP,AED",
    accountingPolicy: business?.accountingPolicy || "IFRS_IAS21_MANAGEMENT",
    fxTranslationMethod: business?.fxTranslationMethod || "CLOSING_AND_AVERAGE_RATE",
  });

  // Transaction form
  const [txForm, setTxForm] = useState({
    country: "United States",
    marketRegion: "North America",
    transactionType: "REVENUE",
    originalAmount: "15000",
    originalCurrency: "USD",
    settlementCurrency: business?.reportingCurrency || "INR",
    transactionDate: new Date().toISOString().slice(0, 10),
    notes: "Enterprise SaaS license invoice",
  });

  // Market revenue form
  const [marketForm, setMarketForm] = useState({
    country: "United States",
    currencyCode: "USD",
    periodLabel: "2026-Q4",
    originalRevenue: "15000",
    originalExpenses: "5200",
    customerCount: "28",
    customerAcquisitionCost: "420",
    growthPercent: "18.5",
  });

  // Global target form
  const [targetForm, setTargetForm] = useState({
    country: "United Kingdom",
    periodType: "QUARTERLY",
    periodLabel: "2026-Q4",
    targetCurrency: "GBP",
    targetAmount: "12000",
    actualAmount: "8000",
  });

  // Exposure form
  const [expForm, setExpForm] = useState({
    exposureType: "RECEIVABLE",
    counterpartyCountry: "United States",
    exposureCurrency: "USD",
    notionalAmount: "25000",
    hedgeRatioPercent: "30",
    settlementStatus: "UNREALIZED",
  });

  // Currency risk simulation form
  const [riskForm, setRiskForm] = useState({
    scenarioName: "USD Appreciation +8% Stress Test",
    baseCurrency: "USD",
    quoteCurrency: business?.reportingCurrency || "INR",
    shockPercent: "8",
    revenueExposureSharePercent: "35",
    supplierCostExposureSharePercent: "18",
    receivablesExposureAmount: "25000",
    payablesExposureAmount: "10000",
    hedgeRatioPercent: "25",
  });

  useEffect(() => {
    if (business) {
      setConfigForm({
        country: business.country || "India",
        primaryOperatingCurrency: business.primaryOperatingCurrency || "INR",
        reportingCurrency: business.reportingCurrency || "INR",
        supportedCurrencies: business.supportedCurrencies || "INR,USD,EUR,GBP,AED",
        accountingPolicy: business.accountingPolicy || "IFRS_IAS21_MANAGEMENT",
        fxTranslationMethod: business.fxTranslationMethod || "CLOSING_AND_AVERAGE_RATE",
      });
      setMatrixBase(business.reportingCurrency || "USD");
    }
  }, [business]);

  const [standaloneMode, setStandaloneMode] = useState(false);

  const isJsonOk = (res) =>
    Boolean(res && res.ok && (res.headers.get("content-type") || "").includes("application/json"));

  const roundCurr = (val, code) => {
    const dec = getCurrencyMeta(code).decimalPlaces;
    const factor = Math.pow(10, dec);
    return Math.round((Number(val) + Number.EPSILON) * factor) / factor;
  };

  const fetchDirectLiveRates = useCallback(async (baseCode) => {
    const code = String(baseCode || "USD").toUpperCase();
    const res = await fetch(`https://open.er-api.com/v6/latest/${encodeURIComponent(code)}`);
    if (!res.ok) throw new Error(`External FX HTTP ${res.status}`);
    const data = await res.json();
    if (data?.result !== "success" || !data?.rates) {
      throw new Error("External FX provider returned invalid payload");
    }
    return {
      rates: data.rates,
      rateDate: new Date().toISOString().slice(0, 10),
      fetchedAt: data.time_last_update_utc || new Date().toISOString(),
      provider: "OPEN_ER_API_DIRECT",
    };
  }, []);

  const rebuildStandaloneSummary = useCallback(
    async (baseMarkets, baseTxs, baseExps, baseTgts, baseRisks, targetCurrOverride) => {
      const rep = String(targetCurrOverride || business?.reportingCurrency || "INR").toUpperCase();
      let liveBundle = null;
      try {
        liveBundle = await fetchDirectLiveRates(rep);
      } catch {
        liveBundle = null;
      }

      const rateToRep = (fromCode) => {
        const fc = String(fromCode || rep).toUpperCase();
        if (fc === rep) return 1;
        if (liveBundle?.rates?.[fc]) {
          // liveBundle has 1 rep = X fc -> 1 fc = 1 / X rep
          return 1 / Number(liveBundle.rates[fc]);
        }
        return null;
      };

      const homeCountry = business?.country || "India";
      let totalRev = 0;
      let totalExp = 0;
      let domRev = 0;
      let intlRev = 0;
      const warnings = [];
      const marketsOut = baseMarkets.map((m) => {
        const r = rateToRep(m.currency_code);
        if (r === null) {
          warnings.push(`Live FX unavailable for ${m.currency_code} -> ${rep}`);
        }
        const usedRate = r ?? 0;
        const cRev = roundCurr(Number(m.original_revenue) * usedRate, rep);
        const cExp = roundCurr(Number(m.original_expenses) * usedRate, rep);
        totalRev += cRev;
        totalExp += cExp;
        const isIntl = m.country.toLowerCase() !== homeCountry.toLowerCase();
        if (isIntl) intlRev += cRev;
        else domRev += cRev;
        return {
          ...m,
          market_type: isIntl ? "INTERNATIONAL" : "DOMESTIC",
          consolidated_revenue: cRev,
          consolidated_expenses: cExp,
          consolidated_profit: roundCurr(cRev - cExp, rep),
          active_consolidated_revenue: cRev,
          active_consolidated_expenses: cExp,
          active_consolidated_profit: roundCurr(cRev - cExp, rep),
          active_exchange_rate: usedRate,
          active_rate_date: liveBundle?.rateDate || m.exchange_rate_date,
          active_provider: liveBundle?.provider || m.exchange_rate_provider,
          reporting_currency: rep,
        };
      });

      const intlPct = totalRev > 0 ? roundCurr((intlRev / totalRev) * 100, "USD") : 0;
      const consTgtSum = baseTgts.reduce((acc, t) => acc + Number(t.consolidated_target_amount || 0), 0);
      const consActSum = baseTgts.reduce((acc, t) => acc + Number(t.consolidated_actual_amount || 0), 0);
      const achPct = consTgtSum > 0 ? roundCurr((consActSum / consTgtSum) * 100, "USD") : 0;

      setDashboard({
        business_id: businessId,
        business_name: business?.businessName || "Enterprise",
        home_country: homeCountry,
        primary_operating_currency: business?.primaryOperatingCurrency || rep,
        reporting_currency: rep,
        consolidated_revenue: roundCurr(totalRev, rep),
        consolidated_expenses: roundCurr(totalExp, rep),
        consolidated_profit: roundCurr(totalRev - totalExp, rep),
        domestic_revenue: roundCurr(domRev, rep),
        international_revenue: roundCurr(intlRev, rep),
        international_revenue_percent: intlPct,
        target_achievement_percent: achPct,
        markets: marketsOut,
        fx_warnings: warnings,
      });

      const incomeMap = {};
      marketsOut.forEach((m) => {
        if (!incomeMap[m.currency_code]) {
          incomeMap[m.currency_code] = {
            original_revenue: 0,
            original_expenses: 0,
            consolidated_revenue: 0,
            consolidated_expenses: 0,
          };
        }
        incomeMap[m.currency_code].original_revenue += Number(m.original_revenue);
        incomeMap[m.currency_code].original_expenses += Number(m.original_expenses);
        incomeMap[m.currency_code].consolidated_revenue += Number(m.consolidated_revenue);
        incomeMap[m.currency_code].consolidated_expenses += Number(m.consolidated_expenses);
      });
      const realizedSum = baseTxs.reduce((s, t) => s + Number(t.realized_fx_gain_loss || 0), 0);
      const unrealizedSum = baseExps.reduce((s, e) => s + Number(e.unrealized_gain_loss || 0), 0);

      setReports({
        business_id: businessId,
        business_name: business?.businessName || "Enterprise",
        reporting_currency: rep,
        report_classification: "MANAGEMENT_REPORTING_NON_STATUTORY",
        accounting_policy: business?.accountingPolicy || "IFRS_IAS21_MANAGEMENT",
        fx_translation_method: business?.fxTranslationMethod || "CLOSING_AND_AVERAGE_RATE",
        compliance_disclaimer:
          "Management financial intelligence report only. Not a legally audited statutory financial statement or local tax filing.",
        consolidated_summary: {
          total_revenue: roundCurr(totalRev, rep),
          total_expenses: roundCurr(totalExp, rep),
          operating_profit: roundCurr(totalRev - totalExp, rep),
          realized_fx_gain_loss: roundCurr(realizedSum, rep),
          unrealized_fx_gain_loss: roundCurr(unrealizedSum, rep),
        },
        currency_wise_income_statement: incomeMap,
      });

      setTransactions(baseTxs);
      setTargets(baseTgts);
      setExposures(baseExps);
      setRiskScenarios(baseRisks);
    },
    [business, businessId, fetchDirectLiveRates]
  );

  const apiFetch = useCallback(
    async (url, options = {}) => {
      const tok = token || localStorage.getItem("twiniq_token");
      const headers = {
        "Content-Type": "application/json",
        ...(options.headers || {}),
        ...(tok ? { Authorization: `Bearer ${tok}` } : {}),
      };
      if (authFetch) {
        return authFetch(url, { ...options, headers });
      }
      return fetch(url, { ...options, headers });
    },
    [authFetch, token]
  );

  const fetchAllGlobalData = useCallback(async () => {
    if (!businessId) return;
    setLoading(true);
    setFxError(null);
    try {
      const qCurr = overrideDashCurrency ? `?reportingCurrency=${overrideDashCurrency}` : "";
      const [
        currRes,
        dashRes,
        txRes,
        tgtRes,
        expRes,
        riskRes,
        repRes,
        convListRes,
      ] = await Promise.all([
        apiFetch(`${API_BASE}/currencies`).catch(() => null),
        apiFetch(`${API_BASE}/businesses/${businessId}/global-revenue${qCurr}`).catch(() => null),
        apiFetch(`${API_BASE}/businesses/${businessId}/transactions`).catch(() => null),
        apiFetch(`${API_BASE}/businesses/${businessId}/global-targets`).catch(() => null),
        apiFetch(`${API_BASE}/businesses/${businessId}/fx-exposures`).catch(() => null),
        apiFetch(`${API_BASE}/businesses/${businessId}/fx-risk`).catch(() => null),
        apiFetch(`${API_BASE}/businesses/${businessId}/global-reports`).catch(() => null),
        apiFetch(`${API_BASE}/fx/conversions?businessId=${businessId}`).catch(() => null),
      ]);

      if (isJsonOk(dashRes)) {
        setStandaloneMode(false);
        if (isJsonOk(currRes)) {
          const list = await currRes.json();
          if (Array.isArray(list) && list.length > 0) setCurrencies(list);
        }
        setDashboard(await dashRes.json());
        if (isJsonOk(txRes)) setTransactions(await txRes.json());
        if (isJsonOk(tgtRes)) setTargets(await tgtRes.json());
        if (isJsonOk(expRes)) setExposures(await expRes.json());
        if (isJsonOk(riskRes)) setRiskScenarios(await riskRes.json());
        if (isJsonOk(repRes)) setReports(await repRes.json());
        if (isJsonOk(convListRes)) setRecentConversions(await convListRes.json());
      } else {
        // Vercel / Offline Standalone Live-FX Mode (no JSON backend reachable)
        setStandaloneMode(true);
        const seedMarkets = [
          { id: 1, country: "India", currency_code: "INR", original_revenue: 1000000, original_expenses: 580000, customer_count: 145, growth_percent: 16.2, exchange_rate_date: new Date().toISOString().slice(0, 10), exchange_rate_provider: "OPEN_ER_API_DIRECT" },
          { id: 2, country: "United States", currency_code: "USD", original_revenue: 15000, original_expenses: 5400, customer_count: 34, growth_percent: 24.5, exchange_rate_date: new Date().toISOString().slice(0, 10), exchange_rate_provider: "OPEN_ER_API_DIRECT" },
          { id: 3, country: "United Kingdom", currency_code: "GBP", original_revenue: 8000, original_expenses: 3100, customer_count: 19, growth_percent: 14.8, exchange_rate_date: new Date().toISOString().slice(0, 10), exchange_rate_provider: "OPEN_ER_API_DIRECT" },
          { id: 4, country: "United Arab Emirates", currency_code: "AED", original_revenue: 20000, original_expenses: 6800, customer_count: 22, growth_percent: 19.1, exchange_rate_date: new Date().toISOString().slice(0, 10), exchange_rate_provider: "OPEN_ER_API_DIRECT" },
        ];
        const rep = String(overrideDashCurrency || business?.reportingCurrency || "INR").toUpperCase();
        const usdLive = rep === "USD" ? null : await fetchDirectLiveRates("USD").catch(() => null);
        const usdToRep = rep === "USD" ? 1 : Number(usdLive?.rates?.[rep] || 0);
        const seedTxs = transactions.length > 0 ? transactions : [
          {
            id: 101,
            transaction_reference: "TX-DEMO-US1",
            country: "United States",
            transaction_type: "REVENUE",
            original_amount: 15000,
            original_currency: "USD",
            converted_reporting_amount: roundCurr(15000 * usdToRep, rep),
            reporting_currency: rep,
            exchange_rate: usdToRep,
            exchange_rate_date: usdLive?.rateDate || new Date().toISOString().slice(0, 10),
            exchange_rate_provider: usdLive?.provider || "UNAVAILABLE",
            is_settled: false,
            unrealized_fx_gain_loss: 0,
            transaction_date: new Date().toISOString().slice(0, 10),
          },
        ];
        const seedTgts = targets.length > 0 ? targets : [
          {
            id: 201,
            country: "United States",
            period_type: "QUARTERLY",
            period_label: "2026-Q4",
            target_currency: "USD",
            target_amount: 20000,
            actual_amount: 15000,
            reporting_currency: rep,
            consolidated_target_amount: roundCurr(20000 * usdToRep, rep),
            consolidated_actual_amount: roundCurr(15000 * usdToRep, rep),
            achievement_percent: 75.0,
          },
        ];
        await rebuildStandaloneSummary(seedMarkets, seedTxs, exposures, seedTgts, riskScenarios, rep);
      }
    } catch (err) {
      setFxError("Unable to load global finance telemetry: " + err.message);
    } finally {
      setLoading(false);
    }
  }, [businessId, overrideDashCurrency, apiFetch, rebuildStandaloneSummary, business?.reportingCurrency]);

  const fetchRateMatrix = useCallback(
    async (baseCode) => {
      try {
        const res = await apiFetch(`${API_BASE}/fx/rates?base=${baseCode}`).catch(() => null);
        if (isJsonOk(res)) {
          setRateMatrix(await res.json());
          return;
        }
        // Fallback directly to CORS-enabled live FX provider on Vercel / standalone
        const live = await fetchDirectLiveRates(baseCode);
        const list = currencies.map((c) => ({
          base_currency: baseCode,
          target_currency: c.code,
          currency_name: c.name,
          symbol: c.symbol,
          status: live.rates[c.code] ? "AVAILABLE" : "UNAVAILABLE",
          rate: live.rates[c.code] ?? null,
          rate_date: live.rateDate,
          fetched_at: live.fetchedAt,
          provider: live.provider,
          is_stale: false,
        }));
        setRateMatrix(list);
      } catch (e) {
        setFxError("Live exchange-rate provider unreachable: " + e.message);
      }
    },
    [apiFetch, fetchDirectLiveRates, currencies]
  );

  useEffect(() => {
    fetchAllGlobalData();
  }, [fetchAllGlobalData]);

  useEffect(() => {
    fetchRateMatrix(matrixBase);
  }, [matrixBase, fetchRateMatrix]);

  const activeReporting =
    dashboard?.reporting_currency ||
    overrideDashCurrency ||
    business?.reportingCurrency ||
    "INR";

  const isAdmin = currentUser?.role === "ROLE_ADMIN";

  const handleSaveConfig = async (e) => {
    e.preventDefault();
    setFxError(null);
    const res = await apiFetch(`${API_BASE}/businesses/${businessId}/currency-config`, {
      method: "PUT",
      body: JSON.stringify(configForm),
    }).catch(() => null);
    if (isJsonOk(res)) {
      const updated = await res.json();
      onBusinessConfigUpdated?.(updated);
      flashMessage?.("Global currency & accounting profile updated!");
      fetchAllGlobalData();
    } else if (standaloneMode || !res || !(res.headers.get("content-type") || "").includes("application/json")) {
      const updated = { ...business, ...configForm };
      onBusinessConfigUpdated?.(updated);
      flashMessage?.(`Updated currency profile (${updated.country} • ${updated.reportingCurrency})`);
      rebuildStandaloneSummary(dashboard?.markets || [], transactions, exposures, targets, riskScenarios, updated.reportingCurrency);
    } else {
      const err = await res.json().catch(() => ({}));
      setFxError(err.error || err.message || "Failed to update currency config");
    }
  };

  const handleRecordTx = async (e) => {
    e.preventDefault();
    setFxError(null);
    const res = await apiFetch(`${API_BASE}/businesses/${businessId}/transactions`, {
      method: "POST",
      body: JSON.stringify(txForm),
    }).catch(() => null);
    if (isJsonOk(res)) {
      flashMessage?.("Immutable multi-currency transaction recorded with live FX rate.");
      fetchAllGlobalData();
    } else if (standaloneMode || !res || !(res.headers.get("content-type") || "").includes("application/json")) {
      const live = await fetchDirectLiveRates(txForm.originalCurrency);
      const rate = txForm.originalCurrency === activeReporting ? 1 : live.rates[activeReporting];
      if (!rate) {
        setFxError(`FX rate unavailable for ${txForm.originalCurrency} -> ${activeReporting}`);
        return;
      }
      const amt = Number(txForm.originalAmount);
      const newTx = {
        id: Date.now(),
        transaction_reference: `TX-${Math.floor(1000 + Math.random() * 9000)}`,
        country: txForm.country,
        transaction_type: txForm.transactionType,
        original_amount: roundCurr(amt, txForm.originalCurrency),
        original_currency: txForm.originalCurrency,
        converted_reporting_amount: roundCurr(amt * rate, activeReporting),
        reporting_currency: activeReporting,
        exchange_rate: rate,
        exchange_rate_date: live.rateDate,
        exchange_rate_provider: live.provider,
        is_settled: false,
        unrealized_fx_gain_loss: 0,
        transaction_date: txForm.transactionDate,
      };
      setTransactions((prev) => [newTx, ...prev]);
      flashMessage?.("Immutable multi-currency transaction recorded with live FX rate.");
    } else {
      const err = await res.json().catch(() => ({}));
      setFxError(err.error || err.message || "FX conversion or transaction creation failed.");
    }
  };

  const handleSettleTx = async (txId) => {
    setFxError(null);
    const res = await apiFetch(`${API_BASE}/businesses/${businessId}/transactions/${txId}/settle`, {
      method: "POST",
      body: JSON.stringify({ settlementDate: new Date().toISOString().slice(0, 10) }),
    }).catch(() => null);
    if (isJsonOk(res)) {
      flashMessage?.("Transaction settled & realized FX gain/loss recorded!");
      fetchAllGlobalData();
    } else if (standaloneMode || !res || !(res.headers.get("content-type") || "").includes("application/json")) {
      setTransactions((prev) =>
        prev.map((t) =>
          t.id === txId ? { ...t, is_settled: true, realized_fx_gain_loss: t.realized_fx_gain_loss || 0 } : t
        )
      );
      flashMessage?.("Transaction settled while preserving original immutable amount!");
    } else {
      const err = await res.json().catch(() => ({}));
      setFxError(err.error || err.message || "Settlement FX rate lookup failed.");
    }
  };

  const handleConvert = async (e) => {
    e.preventDefault();
    setFxError(null);
    const res = await apiFetch(`${API_BASE}/fx/convert`, {
      method: "POST",
      body: JSON.stringify({
        amount: convForm.amount,
        from: convForm.from,
        to: convForm.to,
        date: convForm.date || null,
        businessId,
      }),
    }).catch(() => null);
    if (isJsonOk(res)) {
      setConvResult(await res.json());
      fetchAllGlobalData();
    } else if (standaloneMode || !res || !(res.headers.get("content-type") || "").includes("application/json")) {
      try {
        const live = await fetchDirectLiveRates(convForm.from);
        const rate = convForm.from === convForm.to ? 1 : live.rates[convForm.to];
        if (!rate) throw new Error(`Pair ${convForm.from}/${convForm.to} unavailable.`);
        const converted = roundCurr(Number(convForm.amount) * rate, convForm.to);
        const resultObj = {
          source_amount: roundCurr(Number(convForm.amount), convForm.from),
          source_currency: convForm.from,
          target_amount: converted,
          target_currency: convForm.to,
          exchange_rate: rate,
          rate_date: convForm.date || live.rateDate,
          fetched_at: live.fetchedAt,
          provider: live.provider,
          is_stale: false,
        };
        setConvResult(resultObj);
        setRecentConversions((prev) => [
          {
            id: Date.now(),
            sourceAmount: resultObj.source_amount,
            sourceCurrency: resultObj.source_currency,
            targetAmount: resultObj.target_amount,
            targetCurrency: resultObj.target_currency,
            exchangeRate: rate,
            rateDate: resultObj.rate_date,
            provider: live.provider,
          },
          ...prev,
        ]);
      } catch (err) {
        setFxError("Live exchange-rate conversion unavailable: " + err.message);
      }
    } else {
      const data = await res.json().catch(() => ({}));
      setFxError(data.error || data.message || "Exchange rate unavailable for selected pair/date.");
    }
  };

  const handleRecordMarket = async (e) => {
    e.preventDefault();
    setFxError(null);
    const res = await apiFetch(`${API_BASE}/businesses/${businessId}/global-revenue`, {
      method: "POST",
      body: JSON.stringify({
        ...marketForm,
        customerCount: Number(marketForm.customerCount || 0),
      }),
    }).catch(() => null);
    if (isJsonOk(res)) {
      flashMessage?.("Market revenue recorded with currency traceability!");
      fetchAllGlobalData();
    } else if (standaloneMode || !res || !(res.headers.get("content-type") || "").includes("application/json")) {
      const nextMarkets = [
        {
          id: Date.now(),
          country: marketForm.country,
          currency_code: marketForm.currencyCode,
          original_revenue: Number(marketForm.originalRevenue),
          original_expenses: Number(marketForm.originalExpenses),
          customer_count: Number(marketForm.customerCount || 0),
          growth_percent: Number(marketForm.growthPercent || 0),
          exchange_rate_date: new Date().toISOString().slice(0, 10),
          exchange_rate_provider: "OPEN_ER_API_DIRECT",
        },
        ...(dashboard?.markets || []),
      ];
      await rebuildStandaloneSummary(nextMarkets, transactions, exposures, targets, riskScenarios, activeReporting);
      flashMessage?.("Market entry consolidated with live FX rates!");
    } else {
      const err = await res.json().catch(() => ({}));
      setFxError(err.error || err.message || "Failed to record market revenue.");
    }
  };

  const handleCreateTarget = async (e) => {
    e.preventDefault();
    setFxError(null);
    const res = await apiFetch(`${API_BASE}/businesses/${businessId}/global-targets`, {
      method: "POST",
      body: JSON.stringify(targetForm),
    }).catch(() => null);
    if (isJsonOk(res)) {
      flashMessage?.("Global revenue target created & consolidated!");
      fetchAllGlobalData();
    } else if (standaloneMode || !res || !(res.headers.get("content-type") || "").includes("application/json")) {
      const live = await fetchDirectLiveRates(targetForm.targetCurrency);
      const rate = targetForm.targetCurrency === activeReporting ? 1 : live.rates[activeReporting] || 1;
      const tAmt = Number(targetForm.targetAmount);
      const aAmt = Number(targetForm.actualAmount || 0);
      const nextTargets = [
        {
          id: Date.now(),
          country: targetForm.country,
          period_type: targetForm.periodType,
          period_label: targetForm.periodLabel,
          target_currency: targetForm.targetCurrency,
          target_amount: roundCurr(tAmt, targetForm.targetCurrency),
          actual_amount: roundCurr(aAmt, targetForm.targetCurrency),
          reporting_currency: activeReporting,
          consolidated_target_amount: roundCurr(tAmt * rate, activeReporting),
          consolidated_actual_amount: roundCurr(aAmt * rate, activeReporting),
          achievement_percent: tAmt > 0 ? roundCurr((aAmt / tAmt) * 100, "USD") : 0,
        },
        ...targets,
      ];
      setTargets(nextTargets);
      flashMessage?.("Global revenue target consolidated with live FX!");
    } else {
      const err = await res.json().catch(() => ({}));
      setFxError(err.error || err.message || "Failed to create global revenue target.");
    }
  };

  const handleCreateExposure = async (e) => {
    e.preventDefault();
    setFxError(null);
    const res = await apiFetch(`${API_BASE}/businesses/${businessId}/fx-exposures`, {
      method: "POST",
      body: JSON.stringify(expForm),
    }).catch(() => null);
    if (isJsonOk(res)) {
      flashMessage?.("FX exposure position registered.");
      fetchAllGlobalData();
    } else if (standaloneMode || !res || !(res.headers.get("content-type") || "").includes("application/json")) {
      setExposures((prev) => [{ id: Date.now(), ...expForm, unrealized_gain_loss: 0, realized_gain_loss: 0 }, ...prev]);
      flashMessage?.("FX exposure position registered.");
    } else {
      const err = await res.json().catch(() => ({}));
      setFxError(err.error || err.message || "Failed to register FX exposure.");
    }
  };

  const handleSimulateRisk = async (e) => {
    e.preventDefault();
    setFxError(null);
    const res = await apiFetch(`${API_BASE}/businesses/${businessId}/fx-risk/simulate`, {
      method: "POST",
      body: JSON.stringify(riskForm),
    }).catch(() => null);
    if (isJsonOk(res)) {
      flashMessage?.("FX risk scenario simulated with exposure weighting.");
      fetchAllGlobalData();
    } else if (standaloneMode || !res || !(res.headers.get("content-type") || "").includes("application/json")) {
      const shock = Number(riskForm.shockPercent) / 100;
      const unhedged = Math.max(0, 1 - Number(riskForm.hedgeRatioPercent) / 100);
      const baseRev = Number(dashboard?.consolidated_revenue || 2500000);
      const revImp = roundCurr(baseRev * (Number(riskForm.revenueExposureSharePercent) / 100) * shock * unhedged, activeReporting);
      const costImp = roundCurr(baseRev * 0.78 * (Number(riskForm.supplierCostExposureSharePercent) / 100) * shock * unhedged, activeReporting);
      const live = riskForm.baseCurrency === activeReporting ? null : await fetchDirectLiveRates(riskForm.baseCurrency).catch(() => null);
      const fx = riskForm.baseCurrency === activeReporting ? 1 : Number(live?.rates?.[activeReporting] || 0);
      if (!fx) {
        setFxError(`FX rate unavailable for ${riskForm.baseCurrency}/${activeReporting}. Cannot simulate without live FX.`);
        return;
      }
      const unrealized = roundCurr((Number(riskForm.receivablesExposureAmount) - Number(riskForm.payablesExposureAmount)) * fx * shock * unhedged, activeReporting);
      const sc = {
        id: Date.now(),
        scenario_name: riskForm.scenarioName,
        reporting_currency: activeReporting,
        estimated_revenue_impact: revImp,
        estimated_profit_impact: roundCurr(revImp - costImp, activeReporting),
        unrealized_fx_impact: unrealized,
        realized_fx_impact: 0,
        explanation: `${riskForm.baseCurrency}/${activeReporting} shock ${riskForm.shockPercent}% weighted by ${riskForm.revenueExposureSharePercent}% revenue exposure and ${riskForm.hedgeRatioPercent}% hedge coverage.`,
      };
      setRiskScenarios((prev) => [sc, ...prev]);
      flashMessage?.("FX shock simulated using exposure-weighted math.");
    } else {
      const err = await res.json().catch(() => ({}));
      setFxError(err.error || err.message || "FX risk simulation unavailable.");
    }
  };

  const handleManualOverride = async (e) => {
    e.preventDefault();
    setFxError(null);
    const res = await apiFetch(`${API_BASE}/fx/override`, {
      method: "POST",
      body: JSON.stringify(overrideForm),
    }).catch(() => null);
    if (isJsonOk(res)) {
      flashMessage?.(`Manual FX override saved & audited: ${overrideForm.baseCurrency}/${overrideForm.targetCurrency}`);
      fetchRateMatrix(matrixBase);
    } else {
      const data = res ? await res.json().catch(() => ({})) : {};
      setFxError(data.error || data.message || "Admin privilege & live backend required for audited manual FX override.");
    }
  };

  const handleAddCurrency = async (e) => {
    e.preventDefault();
    setFxError(null);
    const res = await apiFetch(`${API_BASE}/currencies`, {
      method: "POST",
      body: JSON.stringify({
        ...newCurrencyForm,
        code: newCurrencyForm.code.trim().toUpperCase(),
        decimalPlaces: Number(newCurrencyForm.decimalPlaces),
      }),
    });
    if (res.ok) {
      flashMessage?.("New ISO 4217 currency registered!");
      setNewCurrencyForm({ code: "", name: "", symbol: "", decimalPlaces: 2, locale: "en-US" });
      fetchAllGlobalData();
    } else {
      const err = await res.json().catch(() => ({}));
      setFxError(err.error || err.message || "Failed to add currency (Admin role required).");
    }
  };

  const cardStyle = {
    background: "rgba(15, 23, 42, 0.72)",
    border: "1px solid rgba(148, 163, 184, 0.16)",
    borderRadius: "16px",
    padding: "20px",
    marginBottom: "18px",
  };

  const inputStyle = {
    width: "100%",
    padding: "9px 12px",
    borderRadius: "9px",
    border: "1px solid rgba(148, 163, 184, 0.25)",
    background: "rgba(15, 23, 42, 0.85)",
    color: "#F8FAFC",
    fontSize: "13px",
  };

  const marketsList = dashboard?.markets || [];
  const maxCountryRev = Math.max(
    1,
    ...marketsList.map((m) => Number(m.active_consolidated_revenue || m.consolidated_revenue || 0))
  );

  return (
    <div style={{ color: "#E2E8F0" }}>
      {/* Header Banner */}
      <div
        style={{
          ...cardStyle,
          background: "linear-gradient(135deg, rgba(16,185,129,0.14), rgba(59,130,246,0.12), rgba(15,23,42,0.85))",
          display: "flex",
          flexWrap: "wrap",
          justifyContent: "space-between",
          alignItems: "center",
          gap: "14px",
        }}
      >
        <div>
          <div style={{ fontSize: "12px", fontWeight: 700, color: "#34D399", letterSpacing: "0.08em" }}>
            MODULE I • GLOBAL MULTI-CURRENCY FINANCIAL INTELLIGENCE
          </div>
          <h2 style={{ margin: "4px 0", fontSize: "22px", color: "#F8FAFC" }}>
            {business?.businessName || "Enterprise"} — Global Treasury & Cross-Border Twin
          </h2>
          <div style={{ fontSize: "13px", color: "#94A3B8" }}>
            Home Country: <strong>{business?.country || "India"}</strong> • Operating:{" "}
            <strong>{business?.primaryOperatingCurrency || "INR"}</strong> • Reporting:{" "}
            <strong>{activeReporting}</strong>
          </div>
        </div>

        <div style={{ display: "flex", alignItems: "center", gap: "10px", flexWrap: "wrap" }}>
          <label style={{ fontSize: "12px", color: "#94A3B8" }}>Reporting View:</label>
          <select
            value={overrideDashCurrency || activeReporting}
            onChange={(e) => setOverrideDashCurrency(e.target.value)}
            style={{ ...inputStyle, width: "130px" }}
          >
            {currencies.map((c) => (
              <option key={c.code} value={c.code}>
                {c.code} ({c.symbol})
              </option>
            ))}
          </select>
          <button
            type="button"
            onClick={() => setDisplayMode(displayMode === "CONSOLIDATED" ? "ORIGINAL" : "CONSOLIDATED")}
            className="btn-primary"
            style={{ padding: "8px 14px", fontSize: "12px" }}
          >
            {displayMode === "CONSOLIDATED" ? "🔄 Consolidated View" : "🪙 Original Currencies"}
          </button>
          <button
            type="button"
            onClick={fetchAllGlobalData}
            className="btn-secondary"
            style={{ padding: "8px 14px", fontSize: "12px" }}
          >
            {loading ? "Syncing..." : "↻ Refresh FX"}
          </button>
        </div>
      </div>

      {/* Explicit FX Warning / Failure Alert */}
      {(fxError || (dashboard?.fx_warnings && dashboard.fx_warnings.length > 0)) && (
        <div
          style={{
            padding: "12px 16px",
            borderRadius: "12px",
            marginBottom: "16px",
            background: "rgba(239, 68, 68, 0.14)",
            border: "1px solid rgba(239, 68, 68, 0.45)",
            color: "#FCA5A5",
            fontSize: "13px",
          }}
        >
          <strong>⚠️ Exchange-Rate Transparency Notice:</strong>{" "}
          {fxError || dashboard.fx_warnings.join(" | ")}
        </div>
      )}

      {/* Sub-module Selector */}
      <div style={{ display: "flex", flexWrap: "wrap", gap: "8px", marginBottom: "18px" }}>
        {SUB_TABS.map((t) => (
          <button
            key={t.id}
            type="button"
            onClick={() => setSubTab(t.id)}
            style={{
              padding: "9px 14px",
              borderRadius: "10px",
              fontSize: "13px",
              fontWeight: 600,
              cursor: "pointer",
              border:
                subTab === t.id
                  ? "1px solid rgba(52, 211, 153, 0.6)"
                  : "1px solid rgba(148, 163, 184, 0.2)",
              background:
                subTab === t.id ? "rgba(16, 185, 129, 0.2)" : "rgba(15, 23, 42, 0.65)",
              color: subTab === t.id ? "#6EE7B7" : "#CBD5E1",
            }}
          >
            {t.label}
          </button>
        ))}
      </div>

      {/* 1. GLOBAL FINANCE DASHBOARD */}
      {subTab === "overview" && (
        <>
          <div
            style={{
              display: "grid",
              gridTemplateColumns: "repeat(auto-fit, minmax(210px, 1fr))",
              gap: "14px",
              marginBottom: "18px",
            }}
          >
            <div style={cardStyle}>
              <div style={{ fontSize: "12px", color: "#94A3B8" }}>Consolidated Revenue ({activeReporting})</div>
              <div style={{ fontSize: "24px", fontWeight: 700, color: "#34D399", marginTop: "6px" }}>
                {formatCompactMoney(dashboard?.consolidated_revenue || 0, activeReporting)}
              </div>
              <div style={{ fontSize: "11px", color: "#64748B", marginTop: "4px" }}>
                Exact: {formatMoney(dashboard?.consolidated_revenue || 0, activeReporting)}
              </div>
            </div>
            <div style={cardStyle}>
              <div style={{ fontSize: "12px", color: "#94A3B8" }}>International Revenue Share</div>
              <div style={{ fontSize: "24px", fontWeight: 700, color: "#38BDF8", marginTop: "6px" }}>
                {Number(dashboard?.international_revenue_percent || 0).toFixed(1)}%
              </div>
              <div style={{ fontSize: "11px", color: "#64748B", marginTop: "4px" }}>
                Intl: {formatCompactMoney(dashboard?.international_revenue || 0, activeReporting)}
              </div>
            </div>
            <div style={cardStyle}>
              <div style={{ fontSize: "12px", color: "#94A3B8" }}>Consolidated Operating Profit</div>
              <div style={{ fontSize: "24px", fontWeight: 700, color: "#A78BFA", marginTop: "6px" }}>
                {formatCompactMoney(dashboard?.consolidated_profit || 0, activeReporting)}
              </div>
              <div style={{ fontSize: "11px", color: "#64748B", marginTop: "4px" }}>
                Across {marketsList.length} recorded market periods
              </div>
            </div>
            <div style={cardStyle}>
              <div style={{ fontSize: "12px", color: "#94A3B8" }}>Global Target Achievement</div>
              <div style={{ fontSize: "24px", fontWeight: 700, color: "#FBBF24", marginTop: "6px" }}>
                {Number(dashboard?.target_achievement_percent || 0).toFixed(1)}%
              </div>
              <div style={{ fontSize: "11px", color: "#64748B", marginTop: "4px" }}>
                Consolidated against live FX rates
              </div>
            </div>
          </div>

          {/* Business Currency & Accounting Configuration */}
          <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(340px, 1fr))", gap: "18px" }}>
            <div style={cardStyle}>
              <h3 style={{ marginTop: 0, fontSize: "16px" }}>⚙️ Tenant Currency & Accounting Configuration</h3>
              <form onSubmit={handleSaveConfig} style={{ display: "grid", gap: "10px" }}>
                <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: "10px" }}>
                  <div>
                    <label style={{ fontSize: "12px", color: "#94A3B8" }}>Home Country</label>
                    <select
                      value={configForm.country}
                      onChange={(e) => setConfigForm({ ...configForm, country: e.target.value })}
                      style={inputStyle}
                    >
                      {COUNTRIES.map((c) => <option key={c} value={c}>{c}</option>)}
                    </select>
                  </div>
                  <div>
                    <label style={{ fontSize: "12px", color: "#94A3B8" }}>Primary Operating Currency</label>
                    <select
                      value={configForm.primaryOperatingCurrency}
                      onChange={(e) => setConfigForm({ ...configForm, primaryOperatingCurrency: e.target.value })}
                      style={inputStyle}
                    >
                      {currencies.map((c) => <option key={c.code} value={c.code}>{c.code} - {c.name}</option>)}
                    </select>
                  </div>
                </div>
                <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: "10px" }}>
                  <div>
                    <label style={{ fontSize: "12px", color: "#94A3B8" }}>Default Reporting Currency</label>
                    <select
                      value={configForm.reportingCurrency}
                      onChange={(e) => setConfigForm({ ...configForm, reportingCurrency: e.target.value })}
                      style={inputStyle}
                    >
                      {currencies.map((c) => <option key={c.code} value={c.code}>{c.code} - {c.name}</option>)}
                    </select>
                  </div>
                  <div>
                    <label style={{ fontSize: "12px", color: "#94A3B8" }}>FX Translation Method</label>
                    <select
                      value={configForm.fxTranslationMethod}
                      onChange={(e) => setConfigForm({ ...configForm, fxTranslationMethod: e.target.value })}
                      style={inputStyle}
                    >
                      <option value="CLOSING_AND_AVERAGE_RATE">Closing & Average Rate</option>
                      <option value="TEMPORAL_METHOD">Temporal Method</option>
                      <option value="CURRENT_RATE_METHOD">Current Rate Method</option>
                    </select>
                  </div>
                </div>
                <div>
                  <label style={{ fontSize: "12px", color: "#94A3B8" }}>Supported Transaction Currencies (CSV)</label>
                  <input
                    value={configForm.supportedCurrencies}
                    onChange={(e) => setConfigForm({ ...configForm, supportedCurrencies: e.target.value })}
                    style={inputStyle}
                  />
                </div>
                <button type="submit" className="btn-primary" style={{ marginTop: "6px" }}>
                  💾 Save Global Tenant Configuration
                </button>
              </form>
            </div>

            {/* Record Immutable Multi-Currency Transaction */}
            <div style={cardStyle}>
              <h3 style={{ marginTop: 0, fontSize: "16px" }}>🧾 Record Immutable Cross-Border Transaction</h3>
              <form onSubmit={handleRecordTx} style={{ display: "grid", gap: "10px" }}>
                <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: "10px" }}>
                  <div>
                    <label style={{ fontSize: "12px", color: "#94A3B8" }}>Transaction Country</label>
                    <select
                      value={txForm.country}
                      onChange={(e) => setTxForm({ ...txForm, country: e.target.value })}
                      style={inputStyle}
                    >
                      {COUNTRIES.map((c) => <option key={c} value={c}>{c}</option>)}
                    </select>
                  </div>
                  <div>
                    <label style={{ fontSize: "12px", color: "#94A3B8" }}>Transaction Type</label>
                    <select
                      value={txForm.transactionType}
                      onChange={(e) => setTxForm({ ...txForm, transactionType: e.target.value })}
                      style={inputStyle}
                    >
                      <option value="REVENUE">REVENUE</option>
                      <option value="CUSTOMER_RECEIVABLE">CUSTOMER RECEIVABLE</option>
                      <option value="SUPPLIER_PAYMENT">SUPPLIER PAYMENT</option>
                      <option value="EXPENSE">OPERATING EXPENSE</option>
                    </select>
                  </div>
                </div>
                <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr 1fr", gap: "10px" }}>
                  <div>
                    <label style={{ fontSize: "12px", color: "#94A3B8" }}>Original Amount</label>
                    <input
                      type="number"
                      step="0.01"
                      value={txForm.originalAmount}
                      onChange={(e) => setTxForm({ ...txForm, originalAmount: e.target.value })}
                      style={inputStyle}
                      required
                    />
                  </div>
                  <div>
                    <label style={{ fontSize: "12px", color: "#94A3B8" }}>Original Currency</label>
                    <select
                      value={txForm.originalCurrency}
                      onChange={(e) => setTxForm({ ...txForm, originalCurrency: e.target.value })}
                      style={inputStyle}
                    >
                      {currencies.map((c) => <option key={c.code} value={c.code}>{c.code}</option>)}
                    </select>
                  </div>
                  <div>
                    <label style={{ fontSize: "12px", color: "#94A3B8" }}>Tx Date</label>
                    <input
                      type="date"
                      value={txForm.transactionDate}
                      onChange={(e) => setTxForm({ ...txForm, transactionDate: e.target.value })}
                      style={inputStyle}
                    />
                  </div>
                </div>
                <button type="submit" className="btn-primary">
                  🔒 Record Transaction (Preserve Original Value)
                </button>
              </form>
            </div>
          </div>

          {/* Transaction Traceability Ledger */}
          <div style={cardStyle}>
            <h3 style={{ marginTop: 0, fontSize: "16px" }}>📜 Multi-Currency Transaction Traceability Ledger</h3>
            {transactions.length === 0 ? (
              <p style={{ color: "#94A3B8", fontSize: "13px" }}>No international transactions recorded yet for this business.</p>
            ) : (
              <div style={{ overflowX: "auto" }}>
                <table style={{ width: "100%", borderCollapse: "collapse", fontSize: "13px" }}>
                  <thead>
                    <tr style={{ borderBottom: "1px solid rgba(148,163,184,0.2)", color: "#94A3B8", textAlign: "left" }}>
                      <th style={{ padding: "8px" }}>Ref / Date</th>
                      <th style={{ padding: "8px" }}>Country / Type</th>
                      <th style={{ padding: "8px" }}>Original Value (Immutable)</th>
                      <th style={{ padding: "8px" }}>Reporting Value</th>
                      <th style={{ padding: "8px" }}>FX Rate & Source</th>
                      <th style={{ padding: "8px" }}>FX Gain / Loss</th>
                      <th style={{ padding: "8px" }}>Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {transactions.map((t) => (
                      <tr key={t.id} style={{ borderBottom: "1px solid rgba(148,163,184,0.1)" }}>
                        <td style={{ padding: "8px" }}>
                          <strong>{t.transaction_reference}</strong>
                          <div style={{ fontSize: "11px", color: "#64748B" }}>{t.transaction_date}</div>
                        </td>
                        <td style={{ padding: "8px" }}>
                          {t.country}
                          <div style={{ fontSize: "11px", color: "#38BDF8" }}>{t.transaction_type}</div>
                        </td>
                        <td style={{ padding: "8px", fontWeight: 700, color: "#F8FAFC" }}>
                          {formatMoney(t.original_amount, t.original_currency)} ({t.original_currency})
                        </td>
                        <td style={{ padding: "8px", color: "#34D399" }}>
                          {formatMoney(t.converted_reporting_amount, t.reporting_currency)}
                        </td>
                        <td style={{ padding: "8px", fontSize: "11px", color: "#CBD5E1" }}>
                          {Number(t.exchange_rate).toFixed(6)} ({t.exchange_rate_date})
                          <div style={{ color: "#64748B" }}>{t.exchange_rate_provider}</div>
                        </td>
                        <td style={{ padding: "8px", fontSize: "12px" }}>
                          {t.is_settled ? (
                            <span style={{ color: Number(t.realized_fx_gain_loss) >= 0 ? "#34D399" : "#F87171" }}>
                              Realized: {formatMoney(t.realized_fx_gain_loss, t.reporting_currency)}
                            </span>
                          ) : (
                            <span style={{ color: "#FBBF24" }}>
                              Unrealized: {formatMoney(t.unrealized_fx_gain_loss || 0, t.reporting_currency)}
                            </span>
                          )}
                        </td>
                        <td style={{ padding: "8px" }}>
                          {t.is_settled ? (
                            <span style={{ fontSize: "11px", color: "#34D399" }}>✅ Settled</span>
                          ) : (
                            <button
                              type="button"
                              onClick={() => handleSettleTx(t.id)}
                              className="btn-secondary"
                              style={{ padding: "5px 10px", fontSize: "11px" }}
                            >
                              Settle Today
                            </button>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>
        </>
      )}

      {/* 2. CURRENCY CONVERTER */}
      {subTab === "converter" && (
        <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(320px, 1fr))", gap: "18px" }}>
          <div style={cardStyle}>
            <h3 style={{ marginTop: 0 }}>💱 Live & Historical Currency Converter</h3>
            <p style={{ fontSize: "12px", color: "#94A3B8" }}>
              Uses BigDecimal DECIMAL128 precision with ISO 4217 decimal rounding rules (0 decimals for JPY, 2 for standard currencies).
            </p>
            <form onSubmit={handleConvert} style={{ display: "grid", gap: "12px" }}>
              <div>
                <label style={{ fontSize: "12px", color: "#94A3B8" }}>Amount</label>
                <input
                  type="number"
                  step="any"
                  value={convForm.amount}
                  onChange={(e) => setConvForm({ ...convForm, amount: e.target.value })}
                  style={inputStyle}
                  required
                />
              </div>
              <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: "10px" }}>
                <div>
                  <label style={{ fontSize: "12px", color: "#94A3B8" }}>From Currency</label>
                  <select value={convForm.from} onChange={(e) => setConvForm({ ...convForm, from: e.target.value })} style={inputStyle}>
                    {currencies.map((c) => <option key={c.code} value={c.code}>{c.code} - {c.name}</option>)}
                  </select>
                </div>
                <div>
                  <label style={{ fontSize: "12px", color: "#94A3B8" }}>To Currency</label>
                  <select value={convForm.to} onChange={(e) => setConvForm({ ...convForm, to: e.target.value })} style={inputStyle}>
                    {currencies.map((c) => <option key={c.code} value={c.code}>{c.code} - {c.name}</option>)}
                  </select>
                </div>
              </div>
              <div>
                <label style={{ fontSize: "12px", color: "#94A3B8" }}>Historical Rate Date (Optional — leave blank for live spot)</label>
                <input
                  type="date"
                  value={convForm.date}
                  onChange={(e) => setConvForm({ ...convForm, date: e.target.value })}
                  style={inputStyle}
                />
              </div>
              <button type="submit" className="btn-primary">Convert with FX Provenance</button>
            </form>

            {convResult && (
              <div
                style={{
                  marginTop: "16px",
                  padding: "16px",
                  borderRadius: "12px",
                  background: "rgba(16, 185, 129, 0.12)",
                  border: "1px solid rgba(52, 211, 153, 0.35)",
                }}
              >
                <div style={{ fontSize: "12px", color: "#94A3B8" }}>
                  {formatMoney(convResult.source_amount, convResult.source_currency)} ({convResult.source_currency}) =
                </div>
                <div style={{ fontSize: "26px", fontWeight: 700, color: "#34D399", margin: "4px 0" }}>
                  {formatMoney(convResult.target_amount, convResult.target_currency, null, getCurrencyMeta(convResult.target_currency).decimalPlaces)} ({convResult.target_currency})
                </div>
                <div style={{ fontSize: "12px", color: "#CBD5E1" }}>
                  Exchange Rate: <strong>1 {convResult.source_currency} = {Number(convResult.exchange_rate).toFixed(6)} {convResult.target_currency}</strong>
                </div>
                <div style={{ fontSize: "11px", color: "#94A3B8", marginTop: "4px" }}>
                  Date: {convResult.rate_date} • Provider: {convResult.provider} • Retrieved: {convResult.fetched_at}
                  {convResult.is_stale && <span style={{ color: "#FBBF24" }}> (CACHED STALE FALLBACK)</span>}
                </div>
              </div>
            )}
          </div>

          <div style={cardStyle}>
            <h3 style={{ marginTop: 0 }}>🧾 Audited Conversion History</h3>
            {recentConversions.length === 0 ? (
              <p style={{ fontSize: "13px", color: "#94A3B8" }}>Run a conversion to inspect audit records.</p>
            ) : (
              <div style={{ display: "grid", gap: "8px", maxHeight: "380px", overflowY: "auto" }}>
                {recentConversions.map((c) => (
                  <div key={c.id} style={{ padding: "10px", borderRadius: "10px", background: "rgba(30,41,59,0.55)", fontSize: "12px" }}>
                    <div style={{ fontWeight: 700 }}>
                      {formatMoney(c.sourceAmount, c.sourceCurrency)} → {formatMoney(c.targetAmount, c.targetCurrency)}
                    </div>
                    <div style={{ color: "#94A3B8", marginTop: "2px" }}>
                      Rate {Number(c.exchangeRate).toFixed(6)} • {c.rateDate} • {c.provider}
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>
      )}

      {/* 3. INTERNATIONAL REVENUE PLANNER */}
      {subTab === "planner" && (
        <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(340px, 1fr))", gap: "18px" }}>
          <div style={cardStyle}>
            <h3 style={{ marginTop: 0 }}>🎯 Define Country Revenue Target</h3>
            <form onSubmit={handleCreateTarget} style={{ display: "grid", gap: "10px" }}>
              <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: "10px" }}>
                <div>
                  <label style={{ fontSize: "12px", color: "#94A3B8" }}>Country</label>
                  <select value={targetForm.country} onChange={(e) => setTargetForm({ ...targetForm, country: e.target.value })} style={inputStyle}>
                    {COUNTRIES.map((c) => <option key={c} value={c}>{c}</option>)}
                  </select>
                </div>
                <div>
                  <label style={{ fontSize: "12px", color: "#94A3B8" }}>Cadence</label>
                  <select value={targetForm.periodType} onChange={(e) => setTargetForm({ ...targetForm, periodType: e.target.value })} style={inputStyle}>
                    <option value="MONTHLY">MONTHLY</option>
                    <option value="QUARTERLY">QUARTERLY</option>
                    <option value="ANNUAL">ANNUAL</option>
                  </select>
                </div>
              </div>
              <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: "10px" }}>
                <div>
                  <label style={{ fontSize: "12px", color: "#94A3B8" }}>Period Label</label>
                  <input value={targetForm.periodLabel} onChange={(e) => setTargetForm({ ...targetForm, periodLabel: e.target.value })} style={inputStyle} />
                </div>
                <div>
                  <label style={{ fontSize: "12px", color: "#94A3B8" }}>Target Currency</label>
                  <select value={targetForm.targetCurrency} onChange={(e) => setTargetForm({ ...targetForm, targetCurrency: e.target.value })} style={inputStyle}>
                    {currencies.map((c) => <option key={c.code} value={c.code}>{c.code}</option>)}
                  </select>
                </div>
              </div>
              <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: "10px" }}>
                <div>
                  <label style={{ fontSize: "12px", color: "#94A3B8" }}>Target Revenue</label>
                  <input type="number" value={targetForm.targetAmount} onChange={(e) => setTargetForm({ ...targetForm, targetAmount: e.target.value })} style={inputStyle} required />
                </div>
                <div>
                  <label style={{ fontSize: "12px", color: "#94A3B8" }}>Actual Achieved</label>
                  <input type="number" value={targetForm.actualAmount} onChange={(e) => setTargetForm({ ...targetForm, actualAmount: e.target.value })} style={inputStyle} />
                </div>
              </div>
              <button type="submit" className="btn-primary">Save & Consolidate Global Target</button>
            </form>
          </div>

          <div style={cardStyle}>
            <h3 style={{ marginTop: 0 }}>📈 Consolidated Country Target Tracking</h3>
            {targets.length === 0 ? (
              <p style={{ color: "#94A3B8", fontSize: "13px" }}>No country-specific targets configured yet.</p>
            ) : (
              <div style={{ display: "grid", gap: "12px" }}>
                {targets.map((t) => {
                  const pct = Math.min(100, Number(t.achievement_percent || 0));
                  return (
                    <div key={t.id} style={{ padding: "12px", borderRadius: "10px", background: "rgba(30,41,59,0.55)" }}>
                      <div style={{ display: "flex", justifyContent: "space-between", fontSize: "13px", fontWeight: 700 }}>
                        <span>{t.country} • {t.period_type} ({t.period_label})</span>
                        <span style={{ color: "#34D399" }}>{Number(t.achievement_percent).toFixed(1)}%</span>
                      </div>
                      <div style={{ height: "8px", borderRadius: "6px", background: "rgba(15,23,42,0.9)", margin: "8px 0", overflow: "hidden" }}>
                        <div style={{ width: `${pct}%`, height: "100%", background: "linear-gradient(90deg, #10B981, #38BDF8)" }} />
                      </div>
                      <div style={{ fontSize: "11px", color: "#94A3B8", display: "flex", justifyContent: "space-between" }}>
                        <span>Local: {formatMoney(t.actual_amount, t.target_currency)} / {formatMoney(t.target_amount, t.target_currency)}</span>
                        <span>Consolidated: {formatMoney(t.consolidated_actual_amount, t.reporting_currency)} / {formatMoney(t.consolidated_target_amount, t.reporting_currency)}</span>
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        </div>
      )}

      {/* 4. EXCHANGE RATE MONITOR */}
      {subTab === "rates" && (
        <div style={{ display: "grid", gridTemplateColumns: "2fr 1fr", gap: "18px" }}>
          <div style={cardStyle}>
            <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", marginBottom: "12px" }}>
              <h3 style={{ margin: 0 }}>📡 Live Exchange-Rate Matrix</h3>
              <select value={matrixBase} onChange={(e) => setMatrixBase(e.target.value)} style={{ ...inputStyle, width: "140px" }}>
                {currencies.map((c) => <option key={c.code} value={c.code}>Base: {c.code}</option>)}
              </select>
            </div>
            <div style={{ fontSize: "12px", color: "#94A3B8", marginBottom: "12px" }}>
              Updated: <strong>{(Array.isArray(rateMatrix) ? rateMatrix[0]?.fetched_at : rateMatrix?.timestamp) || "—"}</strong> • Data Source transparency enforced per pair
            </div>
            <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fill, minmax(190px, 1fr))", gap: "10px" }}>
              {(Array.isArray(rateMatrix) ? rateMatrix : rateMatrix?.rates || []).map((r) => {
                const targetCurr = r.target_currency || r.targetCurrency;
                const baseCurr = r.base_currency || r.baseCurrency;
                const unavailable = r.status === "UNAVAILABLE" || r.available === false;
                const stale = Boolean(r.is_stale || r.isStale);
                return (
                  <div
                    key={targetCurr}
                    style={{
                      padding: "12px",
                      borderRadius: "10px",
                      background: "rgba(30,41,59,0.6)",
                      border: unavailable ? "1px solid rgba(239,68,68,0.5)" : stale ? "1px solid rgba(251,191,36,0.5)" : "1px solid rgba(52,211,153,0.25)",
                    }}
                  >
                    <div style={{ fontSize: "13px", fontWeight: 700 }}>
                      {baseCurr}/{targetCurr} ({r.symbol || targetCurr})
                    </div>
                    {unavailable ? (
                      <div style={{ color: "#FCA5A5", fontSize: "12px", marginTop: "6px" }}>Unavailable ({r.error})</div>
                    ) : (
                      <>
                        <div style={{ fontSize: "18px", fontWeight: 700, color: "#38BDF8", margin: "4px 0" }}>
                          {Number(r.rate).toFixed(4)}
                        </div>
                        <div style={{ fontSize: "10px", color: "#94A3B8" }}>
                          {r.provider} • {r.rate_date || r.rateDate} {stale ? "⚠️ STALE" : ""}
                        </div>
                      </>
                    )}
                  </div>
                );
              })}
            </div>
          </div>

          <div style={cardStyle}>
            <h3 style={{ marginTop: 0, fontSize: "15px" }}>🔐 Authorized Manual FX Override</h3>
            <p style={{ fontSize: "11px", color: "#94A3B8" }}>
              Requires <code>ROLE_ADMIN</code>. Every manual override is recorded in the audit log with reason and effective date.
            </p>
            {!isAdmin && (
              <div style={{ fontSize: "11px", color: "#FBBF24", marginBottom: "8px" }}>
                Current session is {currentUser?.role || "ROLE_USER"}; submissions will enforce admin authorization on the server.
              </div>
            )}
            <form onSubmit={handleManualOverride} style={{ display: "grid", gap: "8px" }}>
              <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: "8px" }}>
                <select value={overrideForm.baseCurrency} onChange={(e) => setOverrideForm({ ...overrideForm, baseCurrency: e.target.value })} style={inputStyle}>
                  {currencies.map((c) => <option key={c.code} value={c.code}>{c.code}</option>)}
                </select>
                <select value={overrideForm.targetCurrency} onChange={(e) => setOverrideForm({ ...overrideForm, targetCurrency: e.target.value })} style={inputStyle}>
                  {currencies.map((c) => <option key={c.code} value={c.code}>{c.code}</option>)}
                </select>
              </div>
              <input type="number" step="0.000001" placeholder="Override Rate (e.g. 85.25)" value={overrideForm.rate} onChange={(e) => setOverrideForm({ ...overrideForm, rate: e.target.value })} style={inputStyle} required />
              <input type="date" value={overrideForm.rateDate} onChange={(e) => setOverrideForm({ ...overrideForm, rateDate: e.target.value })} style={inputStyle} />
              <input placeholder="Audit reason" value={overrideForm.reason} onChange={(e) => setOverrideForm({ ...overrideForm, reason: e.target.value })} style={inputStyle} required />
              <button type="submit" className="btn-primary">Apply Audited Override</button>
            </form>

            <hr style={{ borderColor: "rgba(148,163,184,0.15)", margin: "14px 0" }} />
            <h4 style={{ margin: "0 0 8px 0", fontSize: "13px" }}>➕ Add ISO 4217 Currency</h4>
            <form onSubmit={handleAddCurrency} style={{ display: "grid", gap: "6px" }}>
              <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: "6px" }}>
                <input placeholder="Code (CHF)" maxLength={3} value={newCurrencyForm.code} onChange={(e) => setNewCurrencyForm({ ...newCurrencyForm, code: e.target.value })} style={inputStyle} required />
                <input placeholder="Symbol (Fr)" value={newCurrencyForm.symbol} onChange={(e) => setNewCurrencyForm({ ...newCurrencyForm, symbol: e.target.value })} style={inputStyle} required />
              </div>
              <input placeholder="Currency Name (Swiss Franc)" value={newCurrencyForm.name} onChange={(e) => setNewCurrencyForm({ ...newCurrencyForm, name: e.target.value })} style={inputStyle} required />
              <button type="submit" className="btn-secondary" style={{ fontSize: "12px" }}>Register ISO Currency</button>
            </form>
          </div>
        </div>
      )}

      {/* 5. CURRENCY RISK SIMULATOR */}
      {subTab === "risk" && (
        <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(340px, 1fr))", gap: "18px" }}>
          <div style={cardStyle}>
            <h3 style={{ marginTop: 0 }}>⚠️ Exposure-Conditioned FX Shock Simulator</h3>
            <p style={{ fontSize: "12px", color: "#94A3B8" }}>
              Models currency appreciation/depreciation conditioned on actual unhedged foreign revenue, supplier payables, and customer receivables.
            </p>
            <form onSubmit={handleSimulateRisk} style={{ display: "grid", gap: "10px" }}>
              <input value={riskForm.scenarioName} onChange={(e) => setRiskForm({ ...riskForm, scenarioName: e.target.value })} style={inputStyle} placeholder="Scenario Name" />
              <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr 1fr", gap: "8px" }}>
                <div>
                  <label style={{ fontSize: "11px", color: "#94A3B8" }}>Foreign Pair</label>
                  <select value={riskForm.baseCurrency} onChange={(e) => setRiskForm({ ...riskForm, baseCurrency: e.target.value })} style={inputStyle}>
                    {currencies.map((c) => <option key={c.code} value={c.code}>{c.code}</option>)}
                  </select>
                </div>
                <div>
                  <label style={{ fontSize: "11px", color: "#94A3B8" }}>Shock (%)</label>
                  <input type="number" step="0.5" value={riskForm.shockPercent} onChange={(e) => setRiskForm({ ...riskForm, shockPercent: e.target.value })} style={inputStyle} />
                </div>
                <div>
                  <label style={{ fontSize: "11px", color: "#94A3B8" }}>Hedge (%)</label>
                  <input type="number" step="1" min="0" max="100" value={riskForm.hedgeRatioPercent} onChange={(e) => setRiskForm({ ...riskForm, hedgeRatioPercent: e.target.value })} style={inputStyle} />
                </div>
              </div>
              <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: "8px" }}>
                <div>
                  <label style={{ fontSize: "11px", color: "#94A3B8" }}>Intl Revenue Exposure (%)</label>
                  <input type="number" value={riskForm.revenueExposureSharePercent} onChange={(e) => setRiskForm({ ...riskForm, revenueExposureSharePercent: e.target.value })} style={inputStyle} />
                </div>
                <div>
                  <label style={{ fontSize: "11px", color: "#94A3B8" }}>Supplier Cost Exposure (%)</label>
                  <input type="number" value={riskForm.supplierCostExposureSharePercent} onChange={(e) => setRiskForm({ ...riskForm, supplierCostExposureSharePercent: e.target.value })} style={inputStyle} />
                </div>
              </div>
              <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: "8px" }}>
                <div>
                  <label style={{ fontSize: "11px", color: "#94A3B8" }}>Open Receivables ({riskForm.baseCurrency})</label>
                  <input type="number" value={riskForm.receivablesExposureAmount} onChange={(e) => setRiskForm({ ...riskForm, receivablesExposureAmount: e.target.value })} style={inputStyle} />
                </div>
                <div>
                  <label style={{ fontSize: "11px", color: "#94A3B8" }}>Open Payables ({riskForm.baseCurrency})</label>
                  <input type="number" value={riskForm.payablesExposureAmount} onChange={(e) => setRiskForm({ ...riskForm, payablesExposureAmount: e.target.value })} style={inputStyle} />
                </div>
              </div>
              <button type="submit" className="btn-primary">⚡ Run FX Shock Simulation</button>
            </form>

            <hr style={{ borderColor: "rgba(148,163,184,0.15)", margin: "16px 0" }} />
            <h4 style={{ margin: "0 0 8px 0", fontSize: "14px" }}>🛡️ Track Open Receivable / Supplier Payable Exposure</h4>
            <form onSubmit={handleCreateExposure} style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: "8px" }}>
              <select value={expForm.exposureType} onChange={(e) => setExpForm({ ...expForm, exposureType: e.target.value })} style={inputStyle}>
                <option value="RECEIVABLE">Customer Receivable</option>
                <option value="PAYABLE">Supplier Payable</option>
              </select>
              <select value={expForm.exposureCurrency} onChange={(e) => setExpForm({ ...expForm, exposureCurrency: e.target.value })} style={inputStyle}>
                {currencies.map((c) => <option key={c.code} value={c.code}>{c.code}</option>)}
              </select>
              <input type="number" placeholder="Notional" value={expForm.notionalAmount} onChange={(e) => setExpForm({ ...expForm, notionalAmount: e.target.value })} style={inputStyle} />
              <button type="submit" className="btn-secondary">Add Exposure ({exposures.length})</button>
            </form>
          </div>

          <div style={cardStyle}>
            <h3 style={{ marginTop: 0 }}>📉 Simulated FX Shock Outcomes (Realized vs Unrealized)</h3>
            {riskScenarios.length === 0 ? (
              <p style={{ color: "#94A3B8", fontSize: "13px" }}>Run an FX shock scenario to inspect conversion gains/losses and profit impacts.</p>
            ) : (
              <div style={{ display: "grid", gap: "12px", maxHeight: "520px", overflowY: "auto" }}>
                {riskScenarios.map((sc) => (
                  <div key={sc.id} style={{ padding: "14px", borderRadius: "12px", background: "rgba(30,41,59,0.6)", border: "1px solid rgba(148,163,184,0.18)" }}>
                    <div style={{ fontWeight: 700, fontSize: "14px", color: "#F8FAFC" }}>{sc.scenario_name}</div>
                    <div style={{ display: "grid", gridTemplateColumns: "repeat(2, 1fr)", gap: "8px", marginTop: "8px", fontSize: "12px" }}>
                      <div>Revenue Impact: <strong style={{ color: Number(sc.estimated_revenue_impact) >= 0 ? "#34D399" : "#F87171" }}>{formatMoney(sc.estimated_revenue_impact, sc.reporting_currency)}</strong></div>
                      <div>Profit Impact: <strong style={{ color: Number(sc.estimated_profit_impact) >= 0 ? "#34D399" : "#F87171" }}>{formatMoney(sc.estimated_profit_impact, sc.reporting_currency)}</strong></div>
                      <div>Unrealized FX G/L: <strong style={{ color: "#FBBF24" }}>{formatMoney(sc.unrealized_fx_impact, sc.reporting_currency)}</strong></div>
                      <div>Realized FX G/L: <strong style={{ color: "#38BDF8" }}>{formatMoney(sc.realized_fx_impact, sc.reporting_currency)}</strong></div>
                    </div>
                    <p style={{ fontSize: "11px", color: "#94A3B8", marginBottom: 0 }}>{sc.explanation}</p>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>
      )}

      {/* 6. COUNTRY-WISE REVENUE COMPARISON */}
      {subTab === "countries" && (
        <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(340px, 1fr))", gap: "18px" }}>
          <div style={cardStyle}>
            <h3 style={{ marginTop: 0 }}>🌐 Record Regional Market Performance</h3>
            <form onSubmit={handleRecordMarket} style={{ display: "grid", gap: "10px" }}>
              <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: "8px" }}>
                <div>
                  <label style={{ fontSize: "12px", color: "#94A3B8" }}>Country</label>
                  <select value={marketForm.country} onChange={(e) => setMarketForm({ ...marketForm, country: e.target.value })} style={inputStyle}>
                    {COUNTRIES.map((c) => <option key={c} value={c}>{c}</option>)}
                  </select>
                </div>
                <div>
                  <label style={{ fontSize: "12px", color: "#94A3B8" }}>Local Currency</label>
                  <select value={marketForm.currencyCode} onChange={(e) => setMarketForm({ ...marketForm, currencyCode: e.target.value })} style={inputStyle}>
                    {currencies.map((c) => <option key={c.code} value={c.code}>{c.code}</option>)}
                  </select>
                </div>
              </div>
              <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: "8px" }}>
                <div>
                  <label style={{ fontSize: "12px", color: "#94A3B8" }}>Local Revenue</label>
                  <input type="number" value={marketForm.originalRevenue} onChange={(e) => setMarketForm({ ...marketForm, originalRevenue: e.target.value })} style={inputStyle} required />
                </div>
                <div>
                  <label style={{ fontSize: "12px", color: "#94A3B8" }}>Local Operating Expenses</label>
                  <input type="number" value={marketForm.originalExpenses} onChange={(e) => setMarketForm({ ...marketForm, originalExpenses: e.target.value })} style={inputStyle} required />
                </div>
              </div>
              <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr 1fr", gap: "8px" }}>
                <div>
                  <label style={{ fontSize: "11px", color: "#94A3B8" }}>New Customers</label>
                  <input type="number" value={marketForm.customerCount} onChange={(e) => setMarketForm({ ...marketForm, customerCount: e.target.value })} style={inputStyle} />
                </div>
                <div>
                  <label style={{ fontSize: "11px", color: "#94A3B8" }}>Local CAC</label>
                  <input type="number" value={marketForm.customerAcquisitionCost} onChange={(e) => setMarketForm({ ...marketForm, customerAcquisitionCost: e.target.value })} style={inputStyle} />
                </div>
                <div>
                  <label style={{ fontSize: "11px", color: "#94A3B8" }}>Market Growth (%)</label>
                  <input type="number" step="0.1" value={marketForm.growthPercent} onChange={(e) => setMarketForm({ ...marketForm, growthPercent: e.target.value })} style={inputStyle} />
                </div>
              </div>
              <button type="submit" className="btn-primary">Save Market Entry</button>
            </form>
          </div>

          <div style={cardStyle}>
            <h3 style={{ marginTop: 0 }}>📊 Normalized Country Comparison ({displayMode === "CONSOLIDATED" ? activeReporting : "Original Local Currencies"})</h3>
            <p style={{ fontSize: "11px", color: "#94A3B8" }}>
              Cross-country bars are strictly normalized via live FX into {activeReporting} so different currency units are never compared directly.
            </p>
            {marketsList.length === 0 ? (
              <p style={{ color: "#94A3B8", fontSize: "13px" }}>Record regional market revenue on the left (e.g., India INR, USA USD, UK GBP, UAE AED).</p>
            ) : (
              <div style={{ display: "grid", gap: "12px" }}>
                {marketsList.map((m) => {
                  const consRev = Number(m.active_consolidated_revenue || m.consolidated_revenue || 0);
                  const pctWidth = Math.max(4, Math.min(100, (consRev / maxCountryRev) * 100));
                  return (
                    <div key={m.id} style={{ padding: "10px", borderRadius: "10px", background: "rgba(30,41,59,0.55)" }}>
                      <div style={{ display: "flex", justifyContent: "space-between", fontSize: "13px", fontWeight: 700 }}>
                        <span>
                          {m.country}{" "}
                          <span style={{ fontSize: "11px", padding: "2px 6px", borderRadius: "6px", background: m.market_type === "INTERNATIONAL" ? "rgba(56,189,248,0.2)" : "rgba(52,211,153,0.2)", color: m.market_type === "INTERNATIONAL" ? "#38BDF8" : "#34D399" }}>
                            {m.market_type}
                          </span>
                        </span>
                        <span>
                          {displayMode === "ORIGINAL"
                            ? formatMoney(m.original_revenue, m.currency_code)
                            : formatMoney(consRev, activeReporting)}
                        </span>
                      </div>
                      <div style={{ height: "8px", borderRadius: "6px", background: "rgba(15,23,42,0.9)", margin: "6px 0", overflow: "hidden" }}>
                        <div style={{ width: `${pctWidth}%`, height: "100%", background: "linear-gradient(90deg, #38BDF8, #8B5CF6)" }} />
                      </div>
                      <div style={{ display: "flex", justifyContent: "space-between", fontSize: "11px", color: "#94A3B8" }}>
                        <span>Local: {formatMoney(m.original_revenue, m.currency_code)} • Rate: {Number(m.active_exchange_rate || m.exchange_rate).toFixed(4)}</span>
                        <span>Profit ({activeReporting}): {formatMoney(m.active_consolidated_profit || m.consolidated_profit, activeReporting)} • Growth: +{Number(m.growth_percent || 0).toFixed(1)}%</span>
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        </div>
      )}

      {/* 7. MULTI-CURRENCY FINANCIAL REPORTS */}
      {subTab === "reports" && (
        <div>
          <div
            style={{
              padding: "12px 16px",
              borderRadius: "12px",
              marginBottom: "16px",
              background: "rgba(251, 191, 36, 0.12)",
              border: "1px solid rgba(251, 191, 36, 0.35)",
              color: "#FDE68A",
              fontSize: "12px",
            }}
          >
            <strong>⚖️ Reporting Scope Disclaimer ({reports?.report_classification || "MANAGEMENT_REPORTING_NON_STATUTORY"}):</strong>{" "}
            {reports?.compliance_disclaimer ||
              "Management financial intelligence report only. Not a legally audited statutory financial statement or local tax filing."}
            <div style={{ marginTop: "4px", color: "#CBD5E1" }}>
              Accounting Policy: <strong>{reports?.accounting_policy}</strong> • Translation Method:{" "}
              <strong>{reports?.fx_translation_method}</strong>
            </div>
          </div>

          <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(220px, 1fr))", gap: "14px", marginBottom: "16px" }}>
            <div style={cardStyle}>
              <div style={{ fontSize: "12px", color: "#94A3B8" }}>Consolidated Revenue ({reports?.reporting_currency || activeReporting})</div>
              <div style={{ fontSize: "20px", fontWeight: 700, color: "#34D399" }}>
                {formatMoney(reports?.consolidated_summary?.total_revenue || 0, reports?.reporting_currency || activeReporting)}
              </div>
            </div>
            <div style={cardStyle}>
              <div style={{ fontSize: "12px", color: "#94A3B8" }}>Consolidated Expenses</div>
              <div style={{ fontSize: "20px", fontWeight: 700, color: "#F87171" }}>
                {formatMoney(reports?.consolidated_summary?.total_expenses || 0, reports?.reporting_currency || activeReporting)}
              </div>
            </div>
            <div style={cardStyle}>
              <div style={{ fontSize: "12px", color: "#94A3B8" }}>Realized FX Gain / Loss</div>
              <div style={{ fontSize: "20px", fontWeight: 700, color: "#38BDF8" }}>
                {formatMoney(reports?.consolidated_summary?.realized_fx_gain_loss || 0, reports?.reporting_currency || activeReporting)}
              </div>
            </div>
            <div style={cardStyle}>
              <div style={{ fontSize: "12px", color: "#94A3B8" }}>Unrealized FX Gain / Loss</div>
              <div style={{ fontSize: "20px", fontWeight: 700, color: "#FBBF24" }}>
                {formatMoney(reports?.consolidated_summary?.unrealized_fx_gain_loss || 0, reports?.reporting_currency || activeReporting)}
              </div>
            </div>
          </div>

          <div style={cardStyle}>
            <h3 style={{ marginTop: 0, fontSize: "16px" }}>📑 Currency-Wise Income Statement</h3>
            <table style={{ width: "100%", borderCollapse: "collapse", fontSize: "13px" }}>
              <thead>
                <tr style={{ borderBottom: "1px solid rgba(148,163,184,0.2)", color: "#94A3B8", textAlign: "left" }}>
                  <th style={{ padding: "8px" }}>Currency</th>
                  <th style={{ padding: "8px" }}>Original Revenue</th>
                  <th style={{ padding: "8px" }}>Original Expenses</th>
                  <th style={{ padding: "8px" }}>Consolidated Revenue ({reports?.reporting_currency || activeReporting})</th>
                  <th style={{ padding: "8px" }}>Consolidated Expenses</th>
                </tr>
              </thead>
              <tbody>
                {Object.entries(reports?.currency_wise_income_statement || {}).map(([curr, row]) => (
                  <tr key={curr} style={{ borderBottom: "1px solid rgba(148,163,184,0.1)" }}>
                    <td style={{ padding: "8px", fontWeight: 700 }}>{curr}</td>
                    <td style={{ padding: "8px" }}>{formatMoney(row.original_revenue, curr)}</td>
                    <td style={{ padding: "8px" }}>{formatMoney(row.original_expenses, curr)}</td>
                    <td style={{ padding: "8px", color: "#34D399" }}>{formatMoney(row.consolidated_revenue, reports?.reporting_currency || activeReporting)}</td>
                    <td style={{ padding: "8px", color: "#F87171" }}>{formatMoney(row.consolidated_expenses, reports?.reporting_currency || activeReporting)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
}
