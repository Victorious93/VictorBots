package com.victorious.bots;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/**
 * Victorious Framework — the one place VictorBots hands a file to another app: a job artifact the owner chose to share.
 *
 * <p>Not exported. Another app can read a file here only through the one-time read grant that comes with the owner's
 * share, for that one address. Read-only: it never writes, inserts, updates or deletes, and it serves only the copies
 * {@link ArtifactFiles#resolve} accepts under {@code cache/artifact_share/}. It reports only the file's name and size.
 */
public final class ArtifactFileProvider extends ContentProvider {
  @Override
  public boolean onCreate() {
    return true;
  }

  private File fileFor(Uri uri) {
    if (getContext() == null || uri == null || !ArtifactFiles.AUTHORITY.equals(uri.getAuthority())) return null;
    return ArtifactFiles.resolve(new File(getContext().getCacheDir(), ArtifactFiles.DIR), uri.getPathSegments());
  }

  @Override
  public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
    if (!"r".equals(mode)) throw new SecurityException("Read only.");
    File f = fileFor(uri);
    if (f == null) throw new FileNotFoundException("Not shared.");
    return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
  }

  @Override
  public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
    File f = fileFor(uri);
    if (f == null) return null;
    MatrixCursor c = new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
    c.addRow(new Object[] {f.getName(), f.length()});
    return c;
  }

  @Override
  public String getType(Uri uri) {
    File f = fileFor(uri);
    return f == null ? null : ArtifactFiles.mimeFor(f.getName());
  }

  @Override
  public Uri insert(Uri uri, ContentValues values) {
    throw new UnsupportedOperationException("Read only.");
  }

  @Override
  public int delete(Uri uri, String selection, String[] selectionArgs) {
    throw new UnsupportedOperationException("Read only.");
  }

  @Override
  public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
    throw new UnsupportedOperationException("Read only.");
  }
}
