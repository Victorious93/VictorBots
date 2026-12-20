package com.victorious.bots;

import java.util.ArrayList;
import java.util.List;

/**
 * Explicit, ordered schema migrations. Fresh installs create the version 1 schema and then run the
 * same migrations as upgraded installs, so there is one path to test. Callers must disable foreign
 * keys while migrating (the table rebuild below follows SQLite's documented procedure) and run
 * foreign_key_check afterwards.
 */
public final class Migrations {
  public static final int VERSION = 13;

  /** The schema shipped in VictorBots 0.1.0 (database version 1), unchanged. */
  public static List<String> v1() {
    List<String> s = new ArrayList<>();
    s.add(
        "CREATE TABLE bots(id INTEGER PRIMARY KEY,name TEXT NOT NULL,description TEXT NOT NULL,"
            + "instructions TEXT NOT NULL,avatar TEXT NOT NULL,image TEXT NOT NULL DEFAULT '')");
    s.add(
        "CREATE TABLE chats(id INTEGER PRIMARY KEY,bot INTEGER NOT NULL REFERENCES bots(id) ON"
            + " DELETE CASCADE,title TEXT NOT NULL,created INTEGER NOT NULL)");
    s.add(
        "CREATE TABLE messages(id INTEGER PRIMARY KEY,chat INTEGER NOT NULL REFERENCES chats(id)"
            + " ON DELETE CASCADE,role TEXT NOT NULL,body TEXT NOT NULL,status TEXT NOT NULL,"
            + "created INTEGER NOT NULL)");
    s.add(
        "CREATE TABLE tasks(id INTEGER PRIMARY KEY,title TEXT NOT NULL,body TEXT NOT NULL,status"
            + " TEXT NOT NULL,created INTEGER NOT NULL)");
    return s;
  }

  private static final String UID = "lower(hex(randomblob(16)))";

  public static List<String> v2() {
    List<String> s = new ArrayList<>();
    // --- bots: stable ids for import/export, per-bot provider/model/policy, project scope ---
    s.add("ALTER TABLE bots ADD COLUMN uid TEXT NOT NULL DEFAULT ''");
    s.add("UPDATE bots SET uid=" + UID);
    s.add("ALTER TABLE bots ADD COLUMN profile INTEGER");
    s.add("ALTER TABLE bots ADD COLUMN model TEXT NOT NULL DEFAULT ''");
    s.add("ALTER TABLE bots ADD COLUMN policy TEXT NOT NULL DEFAULT ''");
    s.add("ALTER TABLE bots ADD COLUMN project TEXT NOT NULL DEFAULT ''");
    s.add("ALTER TABLE bots ADD COLUMN reasoning TEXT NOT NULL DEFAULT ''");
    s.add("ALTER TABLE bots ADD COLUMN role_hint TEXT NOT NULL DEFAULT ''");
    s.add("CREATE UNIQUE INDEX bots_uid ON bots(uid)");
    // --- provider profiles ---
    s.add(
        "CREATE TABLE profiles(id INTEGER PRIMARY KEY,name TEXT NOT NULL,kind TEXT NOT NULL,"
            + "base TEXT NOT NULL DEFAULT '',model TEXT NOT NULL DEFAULT '',pin TEXT NOT NULL"
            + " DEFAULT '',caps TEXT NOT NULL DEFAULT '{}',tested TEXT NOT NULL DEFAULT '{}',"
            + "created INTEGER NOT NULL)");
    s.add("CREATE UNIQUE INDEX profiles_name ON profiles(name)");
    // --- chats rebuilt so team chats need no owning bot (SQLite 12-step procedure) ---
    s.add(
        "CREATE TABLE chats_new(id INTEGER PRIMARY KEY,bot INTEGER REFERENCES bots(id) ON DELETE"
            + " CASCADE,title TEXT NOT NULL,created INTEGER NOT NULL,kind TEXT NOT NULL DEFAULT"
            + " 'dm',config TEXT NOT NULL DEFAULT '{}',summary TEXT NOT NULL DEFAULT '',uid TEXT"
            + " NOT NULL DEFAULT '')");
    s.add(
        "INSERT INTO chats_new(id,bot,title,created,uid) SELECT id,bot,title,created,"
            + UID
            + " FROM chats");
    s.add("DROP TABLE chats");
    s.add("ALTER TABLE chats_new RENAME TO chats");
    s.add("CREATE UNIQUE INDEX chats_uid ON chats(uid)");
    s.add("CREATE INDEX chats_bot ON chats(bot)");
    s.add("CREATE INDEX messages_chat ON messages(chat,id)");
    s.add("ALTER TABLE messages ADD COLUMN author INTEGER NOT NULL DEFAULT 0");
    s.add("ALTER TABLE messages ADD COLUMN meta TEXT NOT NULL DEFAULT '{}'");
    s.add("ALTER TABLE messages ADD COLUMN kind TEXT NOT NULL DEFAULT 'text'");
    s.add("ALTER TABLE tasks ADD COLUMN uid TEXT NOT NULL DEFAULT ''");
    s.add("UPDATE tasks SET uid=" + UID);
    s.add(
        "CREATE TABLE chat_members(chat INTEGER NOT NULL REFERENCES chats(id) ON DELETE CASCADE,"
            + "bot INTEGER NOT NULL REFERENCES bots(id) ON DELETE CASCADE,muted INTEGER NOT NULL"
            + " DEFAULT 0,PRIMARY KEY(chat,bot))");
    s.add(
        "CREATE TABLE rounds(id INTEGER PRIMARY KEY,chat INTEGER NOT NULL REFERENCES chats(id) ON"
            + " DELETE CASCADE,started INTEGER NOT NULL,finished INTEGER,state TEXT NOT NULL,"
            + "reason TEXT NOT NULL DEFAULT '',turns INTEGER NOT NULL DEFAULT 0,tokens INTEGER NOT"
            + " NULL DEFAULT 0,tokens_estimated INTEGER NOT NULL DEFAULT 0)");
    // --- usage ledger: every outbound inference call, with its destination ---
    s.add(
        "CREATE TABLE usage(id INTEGER PRIMARY KEY,ts INTEGER NOT NULL,bot INTEGER,profile"
            + " INTEGER,purpose TEXT NOT NULL,host TEXT NOT NULL,kind TEXT NOT NULL,requested_model"
            + " TEXT NOT NULL DEFAULT '',reported_model TEXT NOT NULL DEFAULT '',in_tokens INTEGER,"
            + "out_tokens INTEGER,latency_ms INTEGER,ttft_ms INTEGER,ok INTEGER NOT NULL,error"
            + " TEXT NOT NULL DEFAULT '')");
    s.add("CREATE INDEX usage_ts ON usage(ts)");
    // --- memory (owner-editable, scoped, with provenance) ---
    s.add(
        "CREATE TABLE memories(id INTEGER PRIMARY KEY,uid TEXT NOT NULL UNIQUE,scope TEXT NOT"
            + " NULL,bot INTEGER REFERENCES bots(id) ON DELETE CASCADE,project TEXT NOT NULL"
            + " DEFAULT '',body TEXT NOT NULL,origin TEXT NOT NULL,status TEXT NOT NULL,"
            + "source_chat INTEGER REFERENCES chats(id) ON DELETE SET NULL,source_msg INTEGER,"
            + "source_label TEXT NOT NULL DEFAULT '',pinned INTEGER NOT NULL DEFAULT 0,created"
            + " INTEGER NOT NULL,updated INTEGER NOT NULL)");
    s.add("CREATE INDEX memories_bot ON memories(bot,status)");
    s.add("CREATE VIRTUAL TABLE memory_fts USING fts4(body)");
    // FTS tables have no foreign keys: keep the index in step when a memory disappears by cascade.
    s.add("CREATE TRIGGER memories_fts_ad AFTER DELETE ON memories BEGIN DELETE FROM memory_fts WHERE docid=old.id; END");
    // --- jobs: persistent, correlated, backend-reported ---
    s.add(
        "CREATE TABLE jobs(id INTEGER PRIMARY KEY,uid TEXT NOT NULL UNIQUE,request_id TEXT NOT"
            + " NULL UNIQUE,title TEXT NOT NULL,bot INTEGER REFERENCES bots(id) ON DELETE SET"
            + " NULL,chat INTEGER REFERENCES chats(id) ON DELETE SET NULL,source_msg INTEGER,"
            + "backend TEXT NOT NULL,profile INTEGER,tool TEXT NOT NULL DEFAULT '',args TEXT NOT"
            + " NULL DEFAULT '{}',state TEXT NOT NULL,state_source TEXT NOT NULL DEFAULT 'local',"
            + "remote_id TEXT NOT NULL DEFAULT '',last_seq INTEGER NOT NULL DEFAULT 0,depends_on"
            + " INTEGER REFERENCES jobs(id) ON DELETE SET NULL,proposed_by INTEGER,created INTEGER"
            + " NOT NULL,updated INTEGER NOT NULL,started INTEGER,finished INTEGER,error TEXT NOT"
            + " NULL DEFAULT '',result TEXT NOT NULL DEFAULT '{}')");
    s.add("CREATE INDEX jobs_state ON jobs(state)");
    s.add(
        "CREATE TABLE job_events(job INTEGER NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,seq"
            + " INTEGER NOT NULL,ts INTEGER NOT NULL,stream TEXT NOT NULL,text TEXT NOT NULL,"
            + "PRIMARY KEY(job,seq))");
    s.add(
        "CREATE TABLE artifacts(id INTEGER PRIMARY KEY,job INTEGER NOT NULL REFERENCES jobs(id) ON"
            + " DELETE CASCADE,remote_name TEXT NOT NULL,kind TEXT NOT NULL,size INTEGER NOT NULL,"
            + "sha256 TEXT NOT NULL,mime TEXT NOT NULL DEFAULT '',local_path TEXT NOT NULL DEFAULT"
            + " '',verified INTEGER NOT NULL DEFAULT 0,UNIQUE(job,remote_name))");
    // --- skills ---
    s.add(
        "CREATE TABLE skills(id INTEGER PRIMARY KEY,uid TEXT NOT NULL UNIQUE,name TEXT NOT NULL"
            + " UNIQUE,description TEXT NOT NULL,version INTEGER NOT NULL DEFAULT 1,body TEXT NOT"
            + " NULL,requires TEXT NOT NULL DEFAULT '[]',builtin INTEGER NOT NULL DEFAULT 0,"
            + "created INTEGER NOT NULL,updated INTEGER NOT NULL)");
    // --- attachments (owner-selected files) ---
    s.add(
        "CREATE TABLE attachments(id INTEGER PRIMARY KEY,message INTEGER NOT NULL REFERENCES"
            + " messages(id) ON DELETE CASCADE,name TEXT NOT NULL,mime TEXT NOT NULL,size INTEGER"
            + " NOT NULL,sha256 TEXT NOT NULL,kind TEXT NOT NULL,body TEXT NOT NULL DEFAULT '',"
            + "path TEXT NOT NULL DEFAULT '',truncated INTEGER NOT NULL DEFAULT 0)");
    // --- routines ---
    s.add(
        "CREATE TABLE routines(id INTEGER PRIMARY KEY,uid TEXT NOT NULL UNIQUE,name TEXT NOT"
            + " NULL,bot INTEGER NOT NULL REFERENCES bots(id) ON DELETE CASCADE,target TEXT NOT"
            + " NULL,profile INTEGER,instruction TEXT NOT NULL,tool TEXT NOT NULL DEFAULT '',args"
            + " TEXT NOT NULL DEFAULT '{}',tz TEXT NOT NULL,schedule TEXT NOT NULL,enabled INTEGER"
            + " NOT NULL DEFAULT 0,overlap TEXT NOT NULL DEFAULT 'skip',missed TEXT NOT NULL"
            + " DEFAULT 'skip',next_run INTEGER,remote_id TEXT NOT NULL DEFAULT '',created INTEGER"
            + " NOT NULL)");
    s.add(
        "CREATE TABLE routine_runs(id INTEGER PRIMARY KEY,routine INTEGER NOT NULL REFERENCES"
            + " routines(id) ON DELETE CASCADE,scheduled INTEGER NOT NULL,started INTEGER,finished"
            + " INTEGER,status TEXT NOT NULL,job INTEGER REFERENCES jobs(id) ON DELETE SET NULL,"
            + "error TEXT NOT NULL DEFAULT '',UNIQUE(routine,scheduled))");
    // --- per-bot connector enablement ---
    s.add(
        "CREATE TABLE bot_connectors(bot INTEGER NOT NULL REFERENCES bots(id) ON DELETE CASCADE,"
            + "connector TEXT NOT NULL,profile INTEGER NOT NULL,tools TEXT NOT NULL DEFAULT"
            + " '[]',PRIMARY KEY(bot,connector))");
    return s;
  }

  /**
   * 0.3.0: a bot may call a connector's read-only tools itself. Existing rows keep today's behaviour
   * (owner-driven reads only): {@code auto} defaults to 0 and {@code workspace} to '' (unset).
   */
  public static List<String> v3() {
    List<String> s = new ArrayList<>();
    s.add("ALTER TABLE bot_connectors ADD COLUMN workspace TEXT NOT NULL DEFAULT ''");
    s.add("ALTER TABLE bot_connectors ADD COLUMN auto INTEGER NOT NULL DEFAULT 0");
    return s;
  }

  /**
   * 0.4.0 (communications agents). Purely additive: no existing table is altered, so every bot, chat, job and memory
   * from 0.3.0 is untouched. Style profiles hold only statistics and short examples of the OWNER'S OWN outgoing
   * messages. Learned preferences and approved examples are separate rows so each can be reviewed and removed.
   */
  public static List<String> v4() {
    List<String> s = new ArrayList<>();
    s.add("CREATE TABLE style_profiles(id INTEGER PRIMARY KEY AUTOINCREMENT,uid TEXT NOT NULL UNIQUE,name TEXT NOT NULL,scope TEXT NOT NULL DEFAULT 'global',"
        + "contacts TEXT NOT NULL DEFAULT '[]',bot_uid TEXT NOT NULL DEFAULT '',strength INTEGER NOT NULL DEFAULT 60,preserve_spelling INTEGER NOT NULL DEFAULT 1,"
        + "learn_from_edits INTEGER NOT NULL DEFAULT 0,current_version INTEGER NOT NULL DEFAULT 0,created INTEGER NOT NULL,updated INTEGER NOT NULL)");
    s.add("CREATE TABLE style_versions(id INTEGER PRIMARY KEY AUTOINCREMENT,profile INTEGER NOT NULL REFERENCES style_profiles(id) ON DELETE CASCADE,"
        + "version INTEGER NOT NULL,stats TEXT NOT NULL,examples TEXT NOT NULL DEFAULT '[]',source_count INTEGER NOT NULL DEFAULT 0,"
        + "sources TEXT NOT NULL DEFAULT '[]',confidence TEXT NOT NULL DEFAULT 'low',note TEXT NOT NULL DEFAULT '',created INTEGER NOT NULL,UNIQUE(profile,version))");
    s.add("CREATE TABLE style_prefs(id INTEGER PRIMARY KEY AUTOINCREMENT,profile INTEGER NOT NULL REFERENCES style_profiles(id) ON DELETE CASCADE,"
        + "kind TEXT NOT NULL,text TEXT NOT NULL DEFAULT '',created INTEGER NOT NULL)");
    s.add("CREATE TABLE style_examples(id INTEGER PRIMARY KEY AUTOINCREMENT,profile INTEGER NOT NULL REFERENCES style_profiles(id) ON DELETE CASCADE,"
        + "text TEXT NOT NULL,source TEXT NOT NULL,created INTEGER NOT NULL)");
    s.add("CREATE TABLE comm_bots(bot INTEGER PRIMARY KEY REFERENCES bots(id) ON DELETE CASCADE,mode TEXT NOT NULL DEFAULT 'APPROVAL',profile_uid TEXT NOT NULL DEFAULT '',"
        + "contacts TEXT NOT NULL DEFAULT '[]',hours_start INTEGER NOT NULL DEFAULT -1,hours_end INTEGER NOT NULL DEFAULT -1,max_per_hour INTEGER NOT NULL DEFAULT 4,"
        + "paused INTEGER NOT NULL DEFAULT 0,disclose INTEGER NOT NULL DEFAULT 1,voice_needs_approval INTEGER NOT NULL DEFAULT 1,updated INTEGER NOT NULL)");
    // One bot per conversation: two bots can never be assigned the same chat.
    s.add("CREATE TABLE comm_assign(conversation TEXT PRIMARY KEY,bot INTEGER NOT NULL REFERENCES bots(id) ON DELETE CASCADE,created INTEGER NOT NULL)");
    s.add("CREATE TABLE comm_activity(id INTEGER PRIMARY KEY AUTOINCREMENT,bot INTEGER NOT NULL REFERENCES bots(id) ON DELETE CASCADE,kind TEXT NOT NULL,"
        + "detail TEXT NOT NULL DEFAULT '',created INTEGER NOT NULL)");
    s.add("CREATE INDEX comm_activity_bot ON comm_activity(bot,created)");
    s.add("CREATE TABLE comm_state(key TEXT PRIMARY KEY,value TEXT NOT NULL)");
    return s;
  }

  /**
   * 0.5.0: per-chat provider switch. Purely additive: one nullable column, so every existing chat
   * keeps inheriting its bot's provider (NULL = inherit). Holds a local profile id only; deleting a
   * profile clears it ({@link Profiles#delete}) and a dangling id is ignored ({@link ChatProvider#chosen}).
   */
  public static List<String> v5() {
    List<String> s = new ArrayList<>();
    s.add("ALTER TABLE chats ADD COLUMN profile INTEGER");
    return s;
  }

  /**
   * 0.6.0: pack provenance. Additive tables and columns so existing bots, chats and routines are
   * unchanged. {@code pack_install} 0 means the row did not come from a pack.
   */
  public static List<String> v6() {
    List<String> s = new ArrayList<>();
    s.add(
        "CREATE TABLE pack_installs(id INTEGER PRIMARY KEY, pack_id TEXT NOT NULL, pack_version TEXT"
            + " NOT NULL, repository TEXT NOT NULL, commit_sha TEXT NOT NULL, sha256 TEXT NOT NULL,"
            + " manifest TEXT NOT NULL, installed INTEGER NOT NULL)");
    s.add("ALTER TABLE bots ADD COLUMN pack_install INTEGER NOT NULL DEFAULT 0");
    s.add("ALTER TABLE bots ADD COLUMN pack_bot_id TEXT NOT NULL DEFAULT ''");
    s.add("ALTER TABLE bots ADD COLUMN pack_modified INTEGER NOT NULL DEFAULT 0");
    s.add("ALTER TABLE routines ADD COLUMN pack_install INTEGER NOT NULL DEFAULT 0");
    s.add("ALTER TABLE routines ADD COLUMN pack_template_id TEXT NOT NULL DEFAULT ''");
    return s;
  }

  /**
   * 0.6.x: pack lineage. One additive column holding a small JSON object (see {@link PackLineage})
   * that records which pack, version and SHA-256 a cloned, built-on or kept-after-uninstall bot
   * came from. Empty means no lineage, so every existing bot is unchanged.
   */
  public static List<String> v7() {
    List<String> s = new ArrayList<>();
    s.add("ALTER TABLE bots ADD COLUMN lineage TEXT NOT NULL DEFAULT ''");
    return s;
  }

  /**
   * 0.7.x: per-bot DroidCommand model. One additive column holding DroidCommand's opaque model id (or
   * empty for "DroidCommand default"). It is an id only: no key, endpoint or label.
   */
  public static List<String> v8() {
    List<String> s = new ArrayList<>();
    s.add("ALTER TABLE bots ADD COLUMN dca_model TEXT NOT NULL DEFAULT ''");
    return s;
  }

  /**
   * 0.8.x: chat search. A full-text index over finished messages ({@code status='done'}), the same FTS4 module the
   * memory search has used since v1, kept in step by triggers so every insert path (chat, teams, routines, restore)
   * is covered without code changes. A message is indexed when it is finished, dropped when it is replaced or
   * deleted (also by cascade), and streaming updates of a waiting reply touch only an absent row. Existing finished
   * messages are indexed once during the upgrade. Additive: no existing table or column changes.
   */
  public static List<String> v9() {
    List<String> s = new ArrayList<>();
    s.add("CREATE VIRTUAL TABLE messages_fts USING fts4(body)");
    s.add("INSERT INTO messages_fts(docid,body) SELECT id,body FROM messages WHERE status='done'");
    s.add("CREATE TRIGGER messages_fts_ai AFTER INSERT ON messages WHEN new.status='done' BEGIN INSERT INTO messages_fts(docid,body) VALUES(new.id,new.body); END");
    s.add("CREATE TRIGGER messages_fts_au AFTER UPDATE OF body,status ON messages BEGIN DELETE FROM messages_fts WHERE docid=old.id; INSERT INTO messages_fts(docid,body) SELECT new.id,new.body WHERE new.status='done'; END");
    s.add("CREATE TRIGGER messages_fts_ad AFTER DELETE ON messages BEGIN DELETE FROM messages_fts WHERE docid=old.id; END");
    return s;
  }

  /**
   * 0.8.x: per-bot model settings. One additive column holding a small JSON object (see {@link ModelSettings}) with
   * temperature, top_p, max_tokens and penalties; empty means "provider default" for all of them, so every existing
   * bot keeps sending exactly what it sent before.
   */
  public static List<String> v10() {
    List<String> s = new ArrayList<>();
    s.add("ALTER TABLE bots ADD COLUMN sampling TEXT NOT NULL DEFAULT ''");
    return s;
  }

  /** Old usage rows cannot be attributed safely: a deleted bot's numeric id can be reused. */
  public static List<String> v11() {
    List<String> s = new ArrayList<>();
    s.add("ALTER TABLE usage ADD COLUMN bot_uid TEXT");
    return s;
  }

  /**
   * Daily cloud budget: estimates stored beside each direct cloud request, used only when the provider did not
   * report that token count. Reported counts stay in in_tokens/out_tokens exactly as before, so the #112 readout
   * is unchanged. Older rows keep NULL estimates and show as unknown when nothing was reported. Additive.
   */
  public static List<String> v12() {
    List<String> s = new ArrayList<>();
    s.add("ALTER TABLE usage ADD COLUMN est_in INTEGER");
    s.add("ALTER TABLE usage ADD COLUMN est_out INTEGER");
    return s;
  }

  /**
   * Outside-content send guard: records outside content that leaves no other stored trace. chats.outside holds
   * "shared" once text shared in from another app was sent in that conversation; bots.outside holds "card" for a
   * bot created from an imported character card. Attached files and tool results are derived from existing rows, so
   * they need no backfill. Empty means none recorded. Additive.
   */
  public static List<String> v13() {
    List<String> s = new ArrayList<>();
    s.add("ALTER TABLE chats ADD COLUMN outside TEXT NOT NULL DEFAULT ''");
    s.add("ALTER TABLE bots ADD COLUMN outside TEXT NOT NULL DEFAULT ''");
    return s;
  }

  public static void run(Db db, List<String> sql) {
    for (String s : sql) db.exec(s);
  }

  /** Brings a database at {@code from} up to {@link #VERSION}. Caller wraps this in a transaction. */
  public static void upgrade(Db db, int from) {
    if (from < 1) run(db, v1());
    if (from < 2) run(db, v2());
    if (from < 3) run(db, v3());
    if (from < 4) run(db, v4());
    if (from < 5) run(db, v5());
    if (from < 6) run(db, v6());
    if (from < 7) run(db, v7());
    if (from < 8) run(db, v8());
    if (from < 9) run(db, v9());
    if (from < 10) run(db, v10());
    if (from < 11) run(db, v11());
    if (from < 12) run(db, v12());
    if (from < 13) run(db, v13());
  }

  private Migrations() {}
}
