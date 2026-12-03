package com.victorious.bots;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Bot avatar images in the app's private files folder ({@code avatar-<botId>.png}, the same names
 * the avatar picker uses). Stores verified pack avatars, deletes them on uninstall, and reads a
 * bot's image back shrunk to the pack limits (at most 512 px and 256 KB) for publishing. Re-encoding
 * through a bitmap also drops any metadata in the file.
 */
final class AvatarFiles implements PackAvatar.Store, PackAvatar.Source {
  private final File dir;

  AvatarFiles(Context c) {
    this.dir = c.getFilesDir();
  }

  @Override
  public String save(long botId, byte[] png) throws Exception {
    BitmapFactory.Options o = new BitmapFactory.Options();
    o.inJustDecodeBounds = true;
    BitmapFactory.decodeByteArray(png, 0, png.length, o);
    if (o.outWidth <= 0 || o.outHeight <= 0 || o.outWidth > Packs.MAX_AVATAR_PX || o.outHeight > Packs.MAX_AVATAR_PX)
      throw new IOException("not a usable image");
    Bitmap b = BitmapFactory.decodeByteArray(png, 0, png.length);
    if (b == null) throw new IOException("image does not decode");
    b.recycle();
    String name = "avatar-" + botId + ".png";
    try (OutputStream out = new FileOutputStream(new File(dir, name))) {
      out.write(png);
    }
    return name;
  }

  @Override
  public void delete(String name) {
    if (PackAvatar.isStoredName(name)) new File(dir, name).delete();
  }

  @Override
  public byte[] pngFor(String storedName) throws Exception {
    if (!PackAvatar.isStoredName(storedName)) return null;
    Bitmap b = BitmapFactory.decodeFile(new File(dir, storedName).getPath());
    if (b == null) return null;
    try {
      int max = Math.max(b.getWidth(), b.getHeight());
      float scale = max > Packs.MAX_AVATAR_PX ? (float) Packs.MAX_AVATAR_PX / max : 1f;
      for (int attempt = 0; attempt < 8; attempt++) {
        int w = Math.max(16, Math.round(b.getWidth() * scale)), h = Math.max(16, Math.round(b.getHeight() * scale));
        Bitmap s = scale == 1f ? b : Bitmap.createScaledBitmap(b, w, h, true);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        boolean ok = s.compress(Bitmap.CompressFormat.PNG, 100, out);
        if (s != b) s.recycle();
        if (ok && out.size() <= Packs.MAX_AVATAR_BYTES) return out.toByteArray();
        scale *= 0.75f;
      }
      return null;
    } finally {
      b.recycle();
    }
  }
}
