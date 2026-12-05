/*
 * Copyright 2026 Adam Stroud
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.adstro.diceware;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Serves text files the way another app shares them, from the test APK's own package and process. That process
 * lacks the Kotlin standard library, which only the app under test carries, so this is Java. Each file's content
 * follows from its name, since nothing a test sets at runtime reaches this process.
 */
public final class SharedFilesProvider extends ContentProvider {
    /** A valid 6⁴-Word list in plain format: one Word per line, in Roll order. */
    public static final String ANIMALS = "animals.txt";

    /** Five Words, where a Word List needs exactly 6ⁿ. */
    public static final String FIVE_WORDS = "five.txt";

    public static Uri uriOf(String name) {
        return Uri.parse("content://dev.adstro.diceware.test.files/" + name);
    }

    private static byte[] content(Uri uri) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        StringBuilder text = new StringBuilder();
        if (ANIMALS.equals(name)) {
            for (int i = 0; i < 1296; i++) text.append("animal").append(i).append('\n');
        } else if (FIVE_WORDS.equals(name)) {
            text.append("one\ntwo\nthree\nfour\nfive\n");
        } else {
            throw new FileNotFoundException("No such shared file");
        }
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        MatrixCursor cursor = new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        try {
            cursor.addRow(new Object[] {uri.getLastPathSegment(), (long) content(uri).length});
        } catch (FileNotFoundException e) {
            return null;
        }
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = new File(getContext().getCacheDir(), uri.getLastPathSegment());
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(content(uri));
        } catch (IOException e) {
            throw new FileNotFoundException("Could not stage the shared file");
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "text/plain";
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
