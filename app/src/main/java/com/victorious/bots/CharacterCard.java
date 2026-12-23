package com.victorious.bots;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Victorious Framework: character card import (Character Card V1, V2 "chara_card_v2" and simple V3 "chara_card_v3").
 *
 * <p>Pure Java. It reads a card from JSON text or from a PNG's tEXt/iTXt chunk ("chara", or "ccv3" for V3, holding
 * base64 JSON), cleans every field, and maps it to a VictorBots bot DRAFT. Nothing is saved here: the review screen
 * shows the draft and the owner decides. Nothing in a card is executed, fetched or logged. A lorebook's entries are
 * offered as memory SUGGESTIONS for the new bot ({@link #lore}): inert until the owner accepts each one. Lorebook
 * settings (triggers, ordering, depth), assets and extensions are not imported (the review lists what was left out).
 *
 * <p>The PNG reader checks the signature, never reads past the buffer, limits chunk size and count, stops at IEND
 * and refuses a file without IEND. Chunk CRCs are not checked; the text still has to be valid base64, UTF-8 and JSON.
 */
public final class CharacterCard {
  /** Largest file read for a card (a .json or a .png). Same as the largest image accepted as an avatar. */
  public static final int MAX_FILE = 8 * 1024 * 1024;
  public static final int MAX_JSON = 1_000_000;
  public static final int MAX_DEPTH = 40;
  public static final int MAX_CHUNK = 4 * 1024 * 1024;
  public static final int MAX_CHUNKS = 4096;
  /** Any one text field is cut here when read (the instructions limit applies later). */
  public static final int FIELD_MAX = 32_000;
  public static final int NAME_MAX = 80, DESCRIPTION_MAX = 240, MAX_TAGS = 20, TAG_MAX = 40, MAX_GREETINGS = 50;
  public static final String SYMBOL = "\u2726";
  /** Lorebook entries read, and memory suggestions made from them, at most. */
  public static final int MAX_LORE_ENTRIES = 100, MAX_LORE_MEMORIES = 200, LORE_PARTS = 4, LORE_KEYS = 6;
  /** Memory origin and source label for suggestions made from a card's lorebook. */
  public static final String LORE_ORIGIN = "card", LORE_SOURCE = "an imported character card's lorebook";

  /** A problem with the input, worded for the owner. */
  public static final class CardException extends Exception {
    public CardException(String message) {
      super(message);
    }
  }

  /** The card, cleaned. Every string is non-null. */
  public static final class Card {
    public String spec = "", name = "", description = "", personality = "", scenario = "", firstMes = "", mesExample = "",
        systemPrompt = "", postHistory = "", creatorNotes = "", creator = "", version = "";
    public List<String> tags = new ArrayList<>(), alternateGreetings = new ArrayList<>();
    /** Lorebook entries as memory suggestions (each at most {@link Memory#MAX_BODY} characters), in card order. */
    public List<String> lore = new ArrayList<>();
    /** What was cut or left out while reading, in plain words. */
    public List<String> notes = new ArrayList<>();
  }

  /** The bot the owner is asked to approve. */
  public static final class BotDraft {
    public final String name, description, instructions, symbol;
    public final boolean instructionsCut;
    public final List<String> notes;

    BotDraft(String name, String description, String instructions, String symbol, boolean cut, List<String> notes) {
      this.name = name;
      this.description = description;
      this.instructions = instructions;
      this.symbol = symbol;
      this.instructionsCut = cut;
      this.notes = Collections.unmodifiableList(notes);
    }
  }

  // ------------------------------------------------------------------ file detection
  private static final byte[] SIG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};

  public static boolean isPng(byte[] b) {
    if (b == null || b.length < SIG.length) return false;
    for (int i = 0; i < SIG.length; i++) if (b[i] != SIG[i]) return false;
    return true;
  }

  /** A whole chosen file: a PNG with a card chunk, or UTF-8 JSON. */
  public static Card fromFile(byte[] file) throws CardException {
    if (file == null || file.length == 0) throw new CardException("The file is empty.");
    if (file.length > MAX_FILE) throw new CardException("The file is larger than 8 MB, so it was not read.");
    if (isPng(file)) return fromPng(file);
    return fromJson(utf8(file, "The file is not a PNG and not UTF-8 text, so it is not a character card."));
  }

  public static Card fromPng(byte[] png) throws CardException {
    String b64 = pngCardText(png);
    byte[] raw;
    try {
      raw = java.util.Base64.getMimeDecoder().decode(b64.trim());
    } catch (IllegalArgumentException e) {
      throw new CardException("The card inside this PNG is not valid base64, so it was not read.");
    }
    if (!strictBase64(b64)) throw new CardException("The card inside this PNG is not valid base64, so it was not read.");
    if (raw.length == 0) throw new CardException("The card inside this PNG is empty.");
    return fromJson(utf8(raw, "The card inside this PNG is not UTF-8 text."));
  }

  private static boolean strictBase64(String s) {
    // the MIME decoder skips unknown characters; a card must contain only base64 characters and white space
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      boolean ok = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '+' || c == '/' || c == '=' || c == '\n' || c == '\r' || c == ' ' || c == '\t';
      if (!ok) return false;
    }
    return true;
  }

  private static String utf8(byte[] b, String error) throws CardException {
    try {
      String s = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString();
      return s.startsWith("\uFEFF") ? s.substring(1) : s;
    } catch (CharacterCodingException e) {
      throw new CardException(error);
    }
  }

  // ------------------------------------------------------------------ PNG chunks
  /**
   * The base64 text of the card chunk: "ccv3" when present, else "chara". Hardened: signature, bounds on every read,
   * chunk length and count limits, stop at IEND, refuse a file that ends before IEND.
   */
  public static String pngCardText(byte[] png) throws CardException {
    if (!isPng(png)) throw new CardException("This is not a PNG file.");
    if (png.length > MAX_FILE) throw new CardException("The file is larger than 8 MB, so it was not read.");
    int pos = SIG.length, chunks = 0;
    String chara = null, ccv3 = null;
    boolean compressed = false, end = false;
    while (true) {
      if (png.length - pos < 12) break; // no room for even an empty chunk: the file ended before IEND
      long length = u32(png, pos);
      if (++chunks > MAX_CHUNKS) throw new CardException("This PNG has too many parts, so it was not read.");
      if (length > MAX_CHUNK) throw new CardException("This PNG has a part that is too large, so it was not read.");
      if (length > (long) png.length - pos - 12) throw new CardException("This PNG is damaged or incomplete (a part runs past the end of the file).");
      String type = new String(png, pos + 4, 4, StandardCharsets.ISO_8859_1);
      for (int i = 0; i < 4; i++) {
        char c = type.charAt(i);
        if (!((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z'))) throw new CardException("This PNG is damaged (a part has an invalid name).");
      }
      int data = pos + 8, len = (int) length;
      if (type.equals("IEND")) {
        end = true;
        break;
      }
      if (type.equals("tEXt") || type.equals("iTXt")) {
        int nul = indexOf(png, data, data + Math.min(len, 80), (byte) 0);
        if (nul > data) {
          String key = new String(png, data, nul - data, StandardCharsets.ISO_8859_1);
          if (key.equals("chara") || key.equals("ccv3")) {
            String text = null;
            if (type.equals("tEXt")) {
              text = new String(png, nul + 1, data + len - nul - 1, StandardCharsets.ISO_8859_1);
            } else {
              int p = nul + 1;
              if (p + 2 <= data + len) {
                int flag = png[p] & 0xff;
                p += 2;
                int lang = indexOf(png, p, data + len, (byte) 0);
                int trans = lang < 0 ? -1 : indexOf(png, lang + 1, data + len, (byte) 0);
                if (trans >= 0) {
                  if (flag != 0) compressed = true;
                  else text = new String(png, trans + 1, data + len - trans - 1, StandardCharsets.UTF_8);
                }
              }
            }
            if (text != null) {
              if (key.equals("ccv3") && ccv3 == null) ccv3 = text;
              if (key.equals("chara") && chara == null) chara = text;
            }
          }
        }
      }
      pos = data + len + 4; // CRC not checked
    }
    if (!end) throw new CardException("This PNG is damaged or incomplete (it has no end marker).");
    if (ccv3 != null) return ccv3;
    if (chara != null) return chara;
    if (compressed) throw new CardException("The card in this PNG is stored compressed, which VictorBots does not read. Export it as a JSON file instead.");
    throw new CardException("This PNG has no character card inside (no \"chara\" or \"ccv3\" text).");
  }

  private static long u32(byte[] b, int at) {
    return ((long) (b[at] & 0xff) << 24) | ((b[at + 1] & 0xff) << 16) | ((b[at + 2] & 0xff) << 8) | (b[at + 3] & 0xff);
  }

  private static int indexOf(byte[] b, int from, int to, byte v) {
    for (int i = Math.max(0, from); i < Math.min(to, b.length); i++) if (b[i] == v) return i;
    return -1;
  }

  // ------------------------------------------------------------------ JSON
  public static Card fromJson(String text) throws CardException {
    if (text == null || text.trim().isEmpty()) throw new CardException("There is no card text.");
    if (text.length() > MAX_JSON) throw new CardException("The card is larger than 1,000,000 characters, so it was not read.");
    if (depth(text) > MAX_DEPTH) throw new CardException("The card is nested too deeply to be a character card.");
    JSONObject o;
    try {
      o = new JSONObject(text.trim());
    } catch (JSONException | StackOverflowError e) {
      throw new CardException("This is not valid JSON, so it is not a character card. Check that you copied the whole card.");
    }
    Card c = new Card();
    String spec = o.optString("spec", "");
    JSONObject d;
    if (spec.equals("chara_card_v2") || spec.equals("chara_card_v3")) {
      d = o.optJSONObject("data");
      if (d == null) throw new CardException("The card says it is " + (spec.endsWith("v2") ? "V2" : "V3") + " but has no \"data\" section.");
      c.spec = spec.endsWith("v2") ? "Character Card V2" : "Character Card V3";
      if (spec.endsWith("v3")) {
        if (d.has("assets")) c.notes.add("Card assets (extra images) were not imported.");
        if (d.has("group_only_greetings")) c.notes.add("Group-only greetings were not imported.");
      }
    } else if (!spec.isEmpty()) {
      throw new CardException("This card uses an unknown format (\"" + ShareIn.oneLine(spec, 40) + "\").");
    } else if (o.has("name") || o.has("char_name")) {
      d = o;
      c.spec = "Character Card V1";
    } else {
      throw new CardException("This JSON is not a character card (no name, and no \"chara_card_v2\" or \"chara_card_v3\" spec).");
    }
    c.name = ShareIn.oneLine(first(d, "name", "char_name"), NAME_MAX);
    if (c.name.isEmpty()) throw new CardException("The card has no character name.");
    c.description = field(c, d, "Description", "description", "char_persona");
    c.personality = field(c, d, "Personality", "personality");
    c.scenario = field(c, d, "Scenario", "scenario", "world_scenario");
    c.firstMes = field(c, d, "First message", "first_mes", "char_greeting");
    c.mesExample = field(c, d, "Example dialogue", "mes_example", "example_dialogue");
    c.systemPrompt = field(c, d, "System prompt", "system_prompt");
    c.postHistory = field(c, d, "Post-history instructions", "post_history_instructions");
    c.creatorNotes = field(c, d, "Creator notes", "creator_notes");
    c.creator = ShareIn.oneLine(first(d, "creator"), 80);
    c.version = ShareIn.oneLine(first(d, "character_version"), 40);
    JSONArray tags = d.optJSONArray("tags");
    if (tags != null) {
      for (int i = 0; i < tags.length() && c.tags.size() < MAX_TAGS; i++) {
        Object t = tags.opt(i);
        if (t instanceof String) {
          String tag = ShareIn.oneLine((String) t, TAG_MAX);
          if (!tag.isEmpty() && !c.tags.contains(tag)) c.tags.add(tag);
        }
      }
      if (tags.length() > MAX_TAGS) c.notes.add("Only the first " + MAX_TAGS + " tags were kept.");
    }
    JSONArray alts = d.optJSONArray("alternate_greetings");
    if (alts != null) {
      for (int i = 0; i < alts.length() && c.alternateGreetings.size() < MAX_GREETINGS; i++) {
        Object t = alts.opt(i);
        if (t instanceof String) {
          String g = clean((String) t);
          if (!g.isEmpty()) c.alternateGreetings.add(g);
        }
      }
    }
    lore(c, d.opt("character_book"));
    if (d.has("extensions") && d.optJSONObject("extensions") != null && d.optJSONObject("extensions").length() > 0) c.notes.add("App-specific extensions in the card were ignored.");
    return c;
  }

  /**
   * A lorebook becomes memory suggestions: each enabled entry with content is one or more facts of at most
   * {@link Memory#MAX_BODY} characters, starting with its keys so that VictorBots' word matching finds it when those
   * words come up. Split at sentence ends into at most {@link #LORE_PARTS} parts; the rest is cut and noted.
   */
  private static void lore(Card c, Object book) {
    if (book == null || book == JSONObject.NULL) return;
    JSONArray entries = book instanceof JSONObject ? ((JSONObject) book).optJSONArray("entries") : null;
    if (entries == null) {
      c.notes.add("The card's lorebook could not be read, so it was not imported.");
      return;
    }
    int read = 0, off = 0, empty = 0, cut = 0, over = 0;
    for (int i = 0; i < entries.length(); i++) {
      JSONObject e = entries.optJSONObject(i);
      if (e == null) {
        empty++;
        continue;
      }
      if (read >= MAX_LORE_ENTRIES || c.lore.size() >= MAX_LORE_MEMORIES) {
        over++;
        continue;
      }
      read++;
      if (e.has("enabled") && !e.optBoolean("enabled", true)) {
        off++;
        continue;
      }
      String content = e.opt("content") instanceof String ? (String) e.opt("content") : "";
      if (content.length() > FIELD_MAX) content = ShareIn.cutAt(content, FIELD_MAX);
      content = ShareIn.oneLine(macros(content, c.name), FIELD_MAX);
      if (content.isEmpty()) {
        empty++;
        continue;
      }
      List<String> keys = new ArrayList<>();
      JSONArray k = e.optJSONArray("keys");
      if (k != null)
        for (int j = 0; j < k.length() && keys.size() < LORE_KEYS; j++)
          if (k.opt(j) instanceof String) {
            String key = ShareIn.oneLine((String) k.opt(j), TAG_MAX);
            if (!key.isEmpty() && !keys.contains(key)) keys.add(key);
          }
      String title = ShareIn.oneLine(first(e, "name", "comment"), 60);
      String head = "Lore" + (title.isEmpty() ? "" : " \u00b7 " + title) + (keys.isEmpty() ? "" : " (" + String.join(", ", keys) + ")");
      head = ShareIn.oneLine(head, 120) + ": ";
      int room = Memory.MAX_BODY - head.length();
      List<String> parts = split(content, room);
      if (parts.size() > LORE_PARTS) {
        parts = new ArrayList<>(parts.subList(0, LORE_PARTS));
        String last = parts.get(LORE_PARTS - 1);
        parts.set(LORE_PARTS - 1, ShareIn.cutAt(last, room - 1) + "\u2026");
        cut++;
      }
      for (String part : parts) if (c.lore.size() < MAX_LORE_MEMORIES) c.lore.add(head + part);
    }
    if (!c.lore.isEmpty())
      c.notes.add(c.lore.size() + " lorebook fact" + (c.lore.size() == 1 ? " is" : "s are") + " offered as memory suggestions for this bot. Nothing from the lorebook reaches a prompt until you accept each one on More → Memory → Suggested.");
    else c.notes.add("The card's lorebook had no entries to import.");
    c.notes.add("Lorebook settings (trigger rules, order, depth, always-on entries) were not imported. Accepted facts are picked like any memory: by matching words in your message.");
    if (off > 0) c.notes.add(off + " disabled lorebook entr" + (off == 1 ? "y was" : "ies were") + " left out.");
    if (empty > 0) c.notes.add(empty + " lorebook entr" + (empty == 1 ? "y" : "ies") + " without text " + (empty == 1 ? "was" : "were") + " left out.");
    if (cut > 0) c.notes.add(cut + " long lorebook entr" + (cut == 1 ? "y was" : "ies were") + " cut after " + LORE_PARTS + " facts.");
    if (over > 0) c.notes.add(over + " more lorebook entr" + (over == 1 ? "y was" : "ies were") + " left out (at most " + MAX_LORE_ENTRIES + " entries and " + MAX_LORE_MEMORIES + " facts).");
  }

  /** Pieces of at most {@code room} characters, broken after a sentence end where possible, else at a space. */
  static List<String> split(String text, int room) {
    List<String> out = new ArrayList<>();
    String rest = text.trim();
    while (!rest.isEmpty()) {
      if (rest.length() <= room) {
        out.add(rest);
        break;
      }
      String window = ShareIn.cutAt(rest, room);
      int at = Math.max(Math.max(window.lastIndexOf(". "), window.lastIndexOf("! ")), window.lastIndexOf("? "));
      if (at >= room / 3) at += 1;
      else {
        at = window.lastIndexOf(' ');
        if (at < room / 3) at = window.length();
      }
      out.add(rest.substring(0, at).trim());
      rest = rest.substring(at).trim();
    }
    return out;
  }

  private static String first(JSONObject d, String... keys) {
    for (String k : keys) {
      Object v = d.opt(k);
      if (v instanceof String && !((String) v).trim().isEmpty()) return (String) v;
    }
    return "";
  }

  private static String field(Card c, JSONObject d, String label, String... keys) {
    String raw = first(d, keys);
    if (raw.length() > FIELD_MAX) {
      c.notes.add(label + " was longer than " + FIELD_MAX + " characters and was cut when read.");
      raw = ShareIn.cutAt(raw, FIELD_MAX);
    }
    return clean(raw);
  }

  /** Control characters (except line feed and tab), direction overrides and lone surrogates removed; trimmed. */
  static String clean(String s) {
    return ShareIn.sanitize(s).trim();
  }

  /** Bracket depth outside strings; a cheap guard before the recursive JSON parser. */
  static int depth(String s) {
    int d = 0, max = 0;
    boolean str = false, esc = false;
    for (int i = 0; i < s.length(); i++) {
      char ch = s.charAt(i);
      if (str) {
        if (esc) esc = false;
        else if (ch == '\\') esc = true;
        else if (ch == '"') str = false;
        continue;
      }
      if (ch == '"') str = true;
      else if (ch == '{' || ch == '[') max = Math.max(max, ++d);
      else if (ch == '}' || ch == ']') d--;
    }
    return max;
  }

  // ------------------------------------------------------------------ mapping
  private static final Pattern CHAR = Pattern.compile("\\{\\{\\s*char\\s*\\}\\}|<BOT>", Pattern.CASE_INSENSITIVE);
  private static final Pattern USER = Pattern.compile("\\{\\{\\s*user\\s*\\}\\}|<USER>", Pattern.CASE_INSENSITIVE);
  private static final Pattern ORIGINAL = Pattern.compile("\\{\\{\\s*original\\s*\\}\\}", Pattern.CASE_INSENSITIVE);

  /** {{char}} and &lt;BOT&gt; become the bot's name; {{user}} and &lt;USER&gt; become "the user"; {{original}} is dropped. */
  public static String macros(String s, String name) {
    if (s == null || s.isEmpty()) return "";
    String t = CHAR.matcher(s).replaceAll(Matcher.quoteReplacement(name));
    t = USER.matcher(t).replaceAll("the user");
    return ORIGINAL.matcher(t).replaceAll("").trim();
  }

  /** Maps a card to a bot draft: labelled instruction sections, a short description, the default symbol. */
  public static BotDraft toBot(Card c) {
    List<String> notes = new ArrayList<>(c.notes);
    String name = c.name;
    StringBuilder ins = new StringBuilder();
    ins.append("You are ").append(name).append(", a character imported from a character card. Stay in character. You reply with text only.");
    section(ins, "System prompt", macros(c.systemPrompt, name));
    section(ins, "Character", macros(c.description, name));
    section(ins, "Personality", macros(c.personality, name));
    section(ins, "Scenario", macros(c.scenario, name));
    String opening = macros(c.firstMes, name);
    if (!opening.isEmpty()) section(ins, "Opening line (use it to start a new conversation when it fits)", opening);
    section(ins, "Final instructions", macros(c.postHistory, name));
    section(ins, "Example dialogue (style reference only, not real history)", macros(c.mesExample, name));
    if (!c.alternateGreetings.isEmpty()) notes.add(c.alternateGreetings.size() + " alternate greeting" + (c.alternateGreetings.size() == 1 ? " was" : "s were") + " not imported (VictorBots has one opening line per bot).");
    if (c.systemPrompt.toLowerCase(Locale.ROOT).contains("{{original}}")) notes.add("{{original}} in the system prompt was removed (VictorBots has no separate default prompt to insert).");
    String full = ins.toString();
    boolean cut = false;
    if (full.length() > Rules.MAX_INSTRUCTIONS) {
      cut = true;
      int keep = Rules.MAX_INSTRUCTIONS;
      String out = full;
      for (int guard = 0; guard < 32; guard++) {
        String body = ShareIn.cutAt(full, keep).replaceAll("\\s+$", "");
        String notice = "\n\n[Imported card cut here: " + (full.length() - body.length()) + " more characters did not fit the " + Rules.MAX_INSTRUCTIONS + "-character instructions limit.]";
        out = body + notice;
        if (out.length() <= Rules.MAX_INSTRUCTIONS) break;
        keep -= out.length() - Rules.MAX_INSTRUCTIONS;
      }
      full = out;
      notes.add(0, "The instructions were cut to fit the " + Rules.MAX_INSTRUCTIONS + "-character limit. The cut is marked at the end of the instructions.");
    }
    return new BotDraft(name, describe(c), full, SYMBOL, cut, notes);
  }

  private static void section(StringBuilder b, String label, String text) {
    if (text == null || text.isEmpty()) return;
    b.append("\n\n## ").append(label).append("\n").append(text);
  }

  /** One line: creator notes (or the start of the description), tags and creator, at most 240 characters. */
  static String describe(Card c) {
    String base = macros(c.creatorNotes, c.name);
    if (base.isEmpty()) base = macros(c.description, c.name);
    StringBuilder b = new StringBuilder(ShareIn.oneLine(base, 160));
    if (!c.tags.isEmpty()) {
      if (b.length() > 0) b.append(" \u00b7 ");
      b.append("Tags: ").append(String.join(", ", c.tags));
    }
    if (!c.creator.isEmpty()) {
      if (b.length() > 0) b.append(" \u00b7 ");
      b.append("by ").append(c.creator);
    }
    if (b.length() == 0) b.append("Imported character card");
    return ShareIn.oneLine(b.toString(), DESCRIPTION_MAX);
  }

  /** Everything the review screen shows, as plain text. */
  public static String review(Card c, BotDraft d) {
    StringBuilder b = new StringBuilder();
    b.append("Format: ").append(c.spec);
    if (!c.creator.isEmpty()) b.append("\nCreator: ").append(c.creator);
    if (!c.version.isEmpty()) b.append("\nCard version: ").append(c.version);
    if (!c.tags.isEmpty()) b.append("\nTags: ").append(String.join(", ", c.tags));
    b.append("\n\nNAME\n").append(d.name);
    b.append("\n\nSYMBOL\n").append(d.symbol);
    b.append("\n\nDESCRIPTION\n").append(d.description);
    b.append("\n\nINSTRUCTIONS (").append(d.instructions.length()).append(" of ").append(Rules.MAX_INSTRUCTIONS).append(" characters)\n").append(d.instructions);
    if (!c.creatorNotes.isEmpty()) b.append("\n\nCREATOR NOTES (shown here; only a one-line summary goes into the description)\n").append(clip(c.creatorNotes, 4000));
    if (!c.lore.isEmpty()) {
      b.append("\n\nLOREBOOK (").append(c.lore.size()).append(" memory suggestion").append(c.lore.size() == 1 ? "" : "s").append("; none is used until you accept it)");
      for (String l : c.lore) b.append("\n\u2022 ").append(l);
    }
    for (int i = 0; i < c.alternateGreetings.size(); i++) b.append("\n\nALTERNATE GREETING ").append(i + 1).append(" (not imported)\n").append(clip(c.alternateGreetings.get(i), 1500));
    if (!d.notes.isEmpty()) {
      b.append("\n\nNOTES");
      for (String n : d.notes) b.append("\n\u2022 ").append(n);
    }
    return b.toString();
  }

  /** The name itself when free, else "Name (card)", "Name (card 2)"…, always at most {@link #NAME_MAX} characters. */
  public static String uniqueName(Db db, String name) {
    String n = name.trim();
    if (db.count("SELECT COUNT(*) n FROM bots WHERE name=?", n) == 0) return n;
    for (int i = 1; i < 100; i++) {
      String suffix = i == 1 ? " (card)" : " (card " + i + ")";
      String candidate = ShareIn.cutAt(n, NAME_MAX - suffix.length()).trim() + suffix;
      if (db.count("SELECT COUNT(*) n FROM bots WHERE name=?", candidate) == 0) return candidate;
    }
    throw new IllegalArgumentException("Too many bots already have this name. Rename one first.");
  }

  private static String clip(String s, int n) {
    return s.length() <= n ? s : ShareIn.cutAt(s, n) + "\u2026 (shortened in this preview)";
  }

  private CharacterCard() {}
}
