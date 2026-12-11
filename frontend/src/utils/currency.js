export const SUPPORTED_CURRENCIES = [
  { code: "INR", name: "Indian Rupee", symbol: "₹", decimalPlaces: 2, locale: "en-IN", region: "India" },
  { code: "USD", name: "US Dollar", symbol: "$", decimalPlaces: 2, locale: "en-US", region: "United States" },
  { code: "EUR", name: "Euro", symbol: "€", decimalPlaces: 2, locale: "de-DE", region: "Eurozone" },
  { code: "GBP", name: "British Pound", symbol: "£", decimalPlaces: 2, locale: "en-GB", region: "United Kingdom" },
  { code: "AED", name: "UAE Dirham", symbol: "د.إ", decimalPlaces: 2, locale: "en-AE", region: "United Arab Emirates" },
  { code: "CAD", name: "Canadian Dollar", symbol: "C$", decimalPlaces: 2, locale: "en-CA", region: "Canada" },
  { code: "AUD", name: "Australian Dollar", symbol: "A$", decimalPlaces: 2, locale: "en-AU", region: "Australia" },
  { code: "SGD", name: "Singapore Dollar", symbol: "S$", decimalPlaces: 2, locale: "en-SG", region: "Singapore" },
  { code: "JPY", name: "Japanese Yen", symbol: "¥", decimalPlaces: 0, locale: "ja-JP", region: "Japan" },
  { code: "SAR", name: "Saudi Riyal", symbol: "﷼", decimalPlaces: 2, locale: "ar-SA", region: "Saudi Arabia" },
];

const META_MAP = SUPPORTED_CURRENCIES.reduce((acc, item) => {
  acc[item.code] = item;
  return acc;
}, {});

export function getCurrencyMeta(code = "INR") {
  const norm = String(code || "INR").trim().toUpperCase();
  return (
    META_MAP[norm] || {
      code: norm,
      name: norm,
      symbol: norm,
      decimalPlaces: 2,
      locale: "en-US",
      region: "Global",
    }
  );
}

export function formatMoney(value, currencyCode = "INR", localeOverride = null, forceDecimals = null) {
  if (value === null || value === undefined || value === "") return "-";
  const num = Number(value);
  if (!Number.isFinite(num)) return "-";
  const meta = getCurrencyMeta(currencyCode);
  const locale = localeOverride || meta.locale || "en-US";
  const maxFrac =
    forceDecimals !== null
      ? forceDecimals
      : meta.decimalPlaces === 0
      ? 0
      : num % 1 === 0
      ? 0
      : meta.decimalPlaces;
  const minFrac = forceDecimals !== null ? forceDecimals : meta.decimalPlaces === 0 ? 0 : num % 1 === 0 ? 0 : meta.decimalPlaces;

  try {
    return new Intl.NumberFormat(locale, {
      style: "currency",
      currency: meta.code,
      minimumFractionDigits: minFrac,
      maximumFractionDigits: maxFrac,
    }).format(num);
  } catch {
    return `${meta.symbol} ${num.toFixed(meta.decimalPlaces)}`;
  }
}

export function formatCompactMoney(value, currencyCode = "INR", localeOverride = null) {
  if (value === null || value === undefined || value === "") return "-";
  const num = Number(value);
  if (!Number.isFinite(num)) return "-";
  const meta = getCurrencyMeta(currencyCode);
  const locale = localeOverride || meta.locale || "en-US";
  try {
    return new Intl.NumberFormat(locale, {
      style: "currency",
      currency: meta.code,
      notation: "compact",
      maximumFractionDigits: meta.decimalPlaces === 0 ? 0 : 2,
    }).format(num);
  } catch {
    return formatMoney(num, currencyCode, localeOverride);
  }
}

export function cleanCurrencyText(text) {
  return text == null ? "" : String(text);
}
