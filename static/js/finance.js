// Pure helpers for virtual-account reporting. No orders or balances are modified here.
const ACCOUNT_FIELDS = ["total", "cash", "positions", "invested", "unrealized", "profit"];

export function aggregateVirtualAccounts(mainAccount, copyProfiles, autopilotAccount = null) {
  if (!Array.isArray(copyProfiles)) throw new TypeError("Профили копирования не загружены");
  const accounts = [];
  const seen = new Set();
  for (const account of [mainAccount, ...copyProfiles, autopilotAccount]) {
    if (!account) continue;
    if (account.id == null) throw new TypeError("У счёта нет идентификатора");
    const id = String(account.id);
    if (seen.has(id)) continue;
    for (const field of ACCOUNT_FIELDS) {
      if (account[field] == null || account[field] === "" || !Number.isFinite(Number(account[field]))) {
        throw new TypeError(`Неизвестный показатель ${field} счёта ${id}`);
      }
    }
    seen.add(id);
    accounts.push(account);
  }
  if (!accounts.length) throw new TypeError("Не найдено ни одного виртуального счёта");
  const sum = (field) => accounts.reduce((total, account) => total + Number(account[field]), 0);
  return {
    accounts,
    total: sum("total"),
    cash: sum("cash"),
    positions: sum("positions"),
    invested: sum("invested"),
    unrealized: sum("unrealized"),
    profit: sum("profit"),
  };
}
