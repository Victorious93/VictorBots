package com.victorious.bots;

import android.content.Context;
import android.content.Intent;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import java.util.ArrayList;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Victorious Framework — the only place that touches speech APIs.
 *
 * <p>Dictation: builds the system's {@code RecognizerIntent} screen. VictorBots never opens the microphone itself
 * (no {@code AudioRecord}, no {@code SpeechRecognizer}, no {@code RECORD_AUDIO}). Read-aloud: one platform
 * {@code TextToSpeech} engine, created on the first tap, stopped when the screen is left and released when the activity is destroyed.
 *
 * <p>Every entry point checks the owner's switch itself, so with voice off no speech API is reached even if a caller
 * forgets to check. This class has no model, network, database or send access. {@code VoiceTest} source-scans that.
 */
final class VoiceIO {
  private TextToSpeech tts;
  private boolean ready;
  private String queued;

  /** The recognizer screen, or null when dictation is off. The caller starts it for a result and never sends the text. */
  static Intent dictationIntent(KV kv) {
    if (!Voice.dictationOn(kv)) return null;
    Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
    i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
    i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
    i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
    i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true); // a request only; the disclosure says so
    i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your message. You can edit it before sending.");
    return i;
  }

  /** The recognizer's text hypotheses, or an empty list. */
  static ArrayList<String> results(Intent data) {
    ArrayList<String> r = data == null ? null : data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
    return r == null ? new ArrayList<String>() : r;
  }

  boolean isSpeaking() {
    return tts != null && ready && tts.isSpeaking();
  }

  /**
   * Speaks one reply the owner tapped. Returns false (without touching TTS) when read-aloud is off or there is
   * nothing to say. The engine starts asynchronously, so a start-up problem is reported later through
   * {@code onProblem}, on the main thread.
   */
  boolean speak(Context ctx, KV kv, String markdown, Consumer<String> onProblem) {
    if (!Voice.readAloudOn(kv)) return false;
    String text = Voice.speakable(markdown);
    if (text.isEmpty()) return false;
    if (tts == null) {
      queued = text;
      tts = new TextToSpeech(ctx.getApplicationContext(), status -> {
        if (tts == null) return; // released before the engine answered
        if (status != TextToSpeech.SUCCESS) {
          release();
          onProblem.accept("This phone's text-to-speech engine could not start.");
          return;
        }
        int lang = tts.setLanguage(Locale.getDefault());
        if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
          release();
          onProblem.accept("Your text-to-speech engine has no voice for this language installed.");
          return;
        }
        ready = true;
        String q = queued;
        queued = null;
        if (q != null) tts.speak(q, TextToSpeech.QUEUE_FLUSH, null, "vb-read-aloud");
      });
      return true;
    }
    if (!ready) {
      queued = text;
      return true;
    }
    tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "vb-read-aloud");
    return true;
  }

  /** Stops speaking now. Does nothing (and creates nothing) when no engine exists. */
  void stop() {
    queued = null;
    if (tts != null && ready) tts.stop();
  }

  /** Stops and releases the engine. */
  void release() {
    queued = null;
    ready = false;
    TextToSpeech t = tts;
    tts = null;
    if (t != null) {
      t.stop();
      t.shutdown();
    }
  }
}
