package com.victorious.bots;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** {@link ChatImages.Files} in the app's private storage ({@code files/chat-images}); no other app can read it. */
public final class ChatImageFiles implements ChatImages.Files {
  private final File dir;

  public ChatImageFiles(Context c) {
    dir = new File(c.getFilesDir(), "chat-images");
  }

  private File file(String name) throws IOException {
    if (!ChatImages.validName(name)) throw new IOException("Not a chat image name.");
    return new File(dir, name);
  }

  @Override
  public byte[] read(String name) throws IOException {
    File f = file(name);
    if (!f.isFile() || f.length() > Attachments.MAX_IMAGE_BYTES) throw new IOException("Missing or too large.");
    return java.nio.file.Files.readAllBytes(f.toPath());
  }

  @Override
  public void write(String name, byte[] bytes) throws IOException {
    if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create the image folder.");
    File f = file(name), tmp = new File(dir, name + ".tmp");
    try (FileOutputStream out = new FileOutputStream(tmp)) {
      out.write(bytes);
      out.getFD().sync();
    }
    if (!tmp.renameTo(f)) {
      tmp.delete();
      throw new IOException("Cannot store the image.");
    }
  }

  @Override
  public void delete(String name) {
    new File(dir, new File(name).getName()).delete();
  }

  @Override
  public List<String> list() {
    List<String> out = new ArrayList<>();
    String[] names = dir.list();
    if (names != null)
      for (String n : names) out.add(n);
    return out;
  }
}
