package com.victorious.bots;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * Android's {@link Attachments.Shrinker}: decodes a picked image with a power-of-two step, turns it
 * upright from its EXIF orientation, scales it to {@link Attachments#MAX_IMAGE_EDGE} and saves it again.
 * Saving again drops every metadata block (camera, time, GPS location). A PNG stays PNG when it fits, so
 * screenshot text stays sharp; anything else becomes JPEG. Runs on a background thread only.
 */
public final class ImageShrink implements Attachments.Shrinker {
  @Override
  public Attachments.Shrunk shrink(byte[] image, String mime) throws IOException {
    BitmapFactory.Options bounds = new BitmapFactory.Options();
    bounds.inJustDecodeBounds = true;
    BitmapFactory.decodeByteArray(image, 0, image.length, bounds);
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
    BitmapFactory.Options opts = new BitmapFactory.Options();
    opts.inSampleSize = Attachments.sampleSize(bounds.outWidth, bounds.outHeight, Attachments.MAX_IMAGE_EDGE);
    Bitmap decoded = BitmapFactory.decodeByteArray(image, 0, image.length, opts);
    if (decoded == null) return null;
    Bitmap upright = rotate(decoded, orientation(image));
    int[] size = Attachments.fit(upright.getWidth(), upright.getHeight(), Attachments.MAX_IMAGE_EDGE);
    Bitmap scaled = size[0] == upright.getWidth() && size[1] == upright.getHeight() ? upright : Bitmap.createScaledBitmap(upright, size[0], size[1], true);
    try {
      int fromW = bounds.outWidth, fromH = bounds.outHeight;
      if (quarterTurn(orientation(image))) {
        fromW = bounds.outHeight;
        fromH = bounds.outWidth;
      }
      byte[] out = null;
      String outMime = "image/jpeg";
      if ("image/png".equals(mime)) {
        out = encode(scaled, Bitmap.CompressFormat.PNG, 100);
        outMime = "image/png";
        if (out.length > Attachments.MAX_IMAGE_BYTES) out = null;
      }
      if (out == null) {
        outMime = "image/jpeg";
        Bitmap opaque = scaled.hasAlpha() ? flatten(scaled) : scaled;
        out = encode(opaque, Bitmap.CompressFormat.JPEG, 85);
        if (out.length > Attachments.MAX_IMAGE_BYTES) out = encode(opaque, Bitmap.CompressFormat.JPEG, 70);
        if (opaque != scaled) opaque.recycle();
      }
      return new Attachments.Shrunk(out, outMime, scaled.getWidth(), scaled.getHeight(), fromW, fromH);
    } finally {
      if (scaled != upright) scaled.recycle();
      if (upright != decoded) upright.recycle();
      decoded.recycle();
    }
  }

  private static int orientation(byte[] image) {
    try {
      return new ExifInterface(new ByteArrayInputStream(image)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
    } catch (IOException | RuntimeException e) {
      return ExifInterface.ORIENTATION_NORMAL;
    }
  }

  private static boolean quarterTurn(int o) {
    return o == ExifInterface.ORIENTATION_ROTATE_90 || o == ExifInterface.ORIENTATION_ROTATE_270 || o == ExifInterface.ORIENTATION_TRANSPOSE || o == ExifInterface.ORIENTATION_TRANSVERSE;
  }

  private static Bitmap rotate(Bitmap b, int o) {
    Matrix m = new Matrix();
    switch (o) {
      case ExifInterface.ORIENTATION_ROTATE_90: m.postRotate(90); break;
      case ExifInterface.ORIENTATION_ROTATE_180: m.postRotate(180); break;
      case ExifInterface.ORIENTATION_ROTATE_270: m.postRotate(270); break;
      case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: m.postScale(-1, 1); break;
      case ExifInterface.ORIENTATION_FLIP_VERTICAL: m.postScale(1, -1); break;
      case ExifInterface.ORIENTATION_TRANSPOSE: m.postRotate(90); m.postScale(-1, 1); break;
      case ExifInterface.ORIENTATION_TRANSVERSE: m.postRotate(270); m.postScale(-1, 1); break;
      default: return b;
    }
    return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
  }

  /** JPEG has no transparency: draw on the app's dark background instead of black. */
  private static Bitmap flatten(Bitmap b) {
    Bitmap out = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
    android.graphics.Canvas c = new android.graphics.Canvas(out);
    c.drawColor(Ui.BG);
    c.drawBitmap(b, 0, 0, null);
    return out;
  }

  private static byte[] encode(Bitmap b, Bitmap.CompressFormat f, int q) {
    ByteArrayOutputStream o = new ByteArrayOutputStream();
    b.compress(f, q, o);
    return o.toByteArray();
  }
}
