package com.victorious.bots;

import java.util.UUID;

/**
 * Persistent UTC-day reservations for a single local endpoint. This is not wired into the gateway
 * yet. A caller must supply an owner-configured cap and a defensible maximum billable size,
 * not a context estimate. It must deny dispatch on a null result or storage failure.
 */
public final class CloudBudgetReservations {
  public static final long MAX_DAILY_TOKENS = 1_000_000_000L;
  private static final long UTC_DAY_MS = 86_400_000L;

  public static final String CREATE_TABLE = "CREATE TABLE cloud_budget_reservations ("
      + "id TEXT PRIMARY KEY NOT NULL, bot_uid TEXT NOT NULL, utc_day INTEGER NOT NULL,"
      + "charge INTEGER NOT NULL CHECK(charge BETWEEN 0 AND " + MAX_DAILY_TOKENS + "),"
      + "settled INTEGER NOT NULL DEFAULT 0 CHECK(settled IN (0,1)))";
  public static final String CREATE_INDEX = "CREATE INDEX cloud_budget_bucket"
      + " ON cloud_budget_reservations(bot_uid,utc_day)";

  /**
   * Returns the durable, opaque reservation id, or null if the full provided ceiling cannot fit.
   * The check and insert share one SQLite write statement, even across database connections.
   */
  public static String reserve(Db db, String botUid, long at, long cap, long ceiling) {
    if (botUid == null || botUid.trim().isEmpty() || botUid.length() > 128 || at < 0
        || cap < 1 || cap > MAX_DAILY_TOKENS || ceiling < 1 || ceiling > cap) return null;
    long day = at / UTC_DAY_MS;
    String id = UUID.randomUUID().toString();
    int changed = db.update(
        "INSERT INTO cloud_budget_reservations(id,bot_uid,utc_day,charge)"
            + " SELECT ?,?,?,? WHERE COALESCE((SELECT SUM(charge) FROM cloud_budget_reservations"
            + " WHERE bot_uid=? AND utc_day=?),0)<=?",
        id, botUid, day, ceiling, botUid, day, cap - ceiling);
    return changed == 1 ? id : null;
  }

  /**
   * Settles exactly once. Missing usage keeps the full reservation; zero is allowed only when
   * verified by the caller. A real overage debits more and can block later calls; values above the
   * maximum supported cap saturate because every supported cap is then already exhausted.
   */
  public static boolean settle(Db db, String reservationId, Long actualTokens) {
    if (reservationId == null || actualTokens != null && actualTokens < 0) return false;
    Long charge = actualTokens == null ? null : Math.min(actualTokens, MAX_DAILY_TOKENS);
    return db.update(
        "UPDATE cloud_budget_reservations SET charge=COALESCE(?,charge),settled=1"
            + " WHERE id=? AND settled=0", charge, reservationId) == 1;
  }

  private CloudBudgetReservations() {}
}
