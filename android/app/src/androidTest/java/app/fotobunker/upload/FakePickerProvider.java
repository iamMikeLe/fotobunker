package app.fotobunker.upload;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;

/**
 * A test double for the photo picker: serves the bytes it is given through {@code call}, named by an id, with a size
 * and no pixel size or time taken. The provider of a test app runs in the test app's own process, which has no Kotlin
 * runtime, so it is written in Java, and the bytes go in through a call instead of a static.
 */
public class FakePickerProvider extends ContentProvider {
    public static final String BYTES = "bytes";
    public static final Uri URI = Uri.parse("content://app.fotobunker.test.picker/media/1000000099");

    private File file() {
        return new File(getContext().getCacheDir(), "picked.jpg");
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        try {
            Files.write(file().toPath(), extras.getByteArray(BYTES));
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
        return null;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        MatrixCursor cursor = new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        cursor.addRow(new Object[] {"1000000099.jpg", file().length()});
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        return "image/jpeg";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(file(), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
