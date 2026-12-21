package com.harringa.mytime.transfer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.ContentResolver;
import android.content.Intent;
import android.content.UriPermission;
import android.net.Uri;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowContentResolver;

import java.io.Closeable;
import java.io.IOException;
import java.util.Set;
import java.util.stream.Collectors;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = DocumentAccessTest.RefusingContentResolver.class)
public class DocumentAccessTest {

    private static final Uri DOCUMENT = Uri.parse("content://com.example.documents/document/7");
    private static final Uri ANOTHER = Uri.parse("content://com.example.documents/document/8");

    private static final int READ = Intent.FLAG_GRANT_READ_URI_PERMISSION;
    private static final int READ_AND_WRITE = READ | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;

    private final ContentResolver contentResolver = ApplicationProvider.getApplicationContext().getContentResolver();
    private final DocumentAccess access = new DocumentAccess(contentResolver);

    @Before
    public void refuseNothing() {
        RefusingContentResolver.refuses = false;
    }

    @Test
    public void theAccessIsKeptUntilTheTransferEnds() throws IOException {
        final Closeable export = access.keep(DOCUMENT, READ_AND_WRITE);

        assertEquals(Set.of(DOCUMENT), kept());
        final UriPermission permission = contentResolver.getPersistedUriPermissions().get(0);
        assertTrue(permission.isReadPermission());
        assertTrue(permission.isWritePermission());

        export.close();
        assertEquals(Set.of(), kept());
    }

    @Test
    public void anImportKeepsNoAccessToWrite() throws IOException {
        final Closeable anImport = access.keep(DOCUMENT, READ);

        assertFalse(contentResolver.getPersistedUriPermissions().get(0).isWritePermission());

        anImport.close();
        assertEquals(Set.of(), kept());
    }

    // They share the one access to the document
    @Test
    public void theFirstOfTwoTransfersToEndDoesNotTakeTheAccessFromTheOther() throws IOException {
        final Closeable first = access.keep(DOCUMENT, READ_AND_WRITE);
        final Closeable second = access.keep(DOCUMENT, READ_AND_WRITE);
        final Closeable third = access.keep(ANOTHER, READ);

        first.close();
        assertEquals(Set.of(DOCUMENT, ANOTHER), kept());
        third.close();
        assertTrue(kept().contains(DOCUMENT));

        second.close();
        assertEquals(Set.of(), kept());
    }

    // The picker gives the access before the app hears of it. A transfer of the same document
    // that ends in between must not give that back.
    @Test
    public void nothingIsGivenBackWhileThePickerIsOpen() throws IOException {
        final Closeable first = access.keep(DOCUMENT, READ_AND_WRITE);
        access.pickerOpened();

        first.close();
        assertEquals(Set.of(DOCUMENT), kept());

        final Closeable second = access.keep(DOCUMENT, READ_AND_WRITE);
        access.pickerClosed();
        assertEquals(Set.of(DOCUMENT), kept());
        second.close();
        assertEquals(Set.of(), kept());
    }

    // Or the user backs out of the picker
    @Test
    public void whatWasNotGivenBackWhileThePickerWasOpenIsGivenBackAfterIt() throws IOException {
        final Closeable transfer = access.keep(DOCUMENT, READ);
        access.pickerOpened();
        transfer.close();

        access.pickerClosed();

        assertEquals(Set.of(), kept());
    }

    // What a process that was stopped during a transfer had kept
    @Test
    public void accessLeftOverFromAnEarlierProcessIsGivenBack() throws IOException {
        contentResolver.takePersistableUriPermission(ANOTHER, READ_AND_WRITE);

        access.keep(DOCUMENT, READ).close();

        assertEquals(Set.of(), kept());
    }

    @Test
    public void aDocumentWhoseAccessCannotBeKeptIsNoReasonToStop() throws IOException {
        RefusingContentResolver.refuses = true;
        access.keep(DOCUMENT, READ).close();

        // Nor is one whose access went away in the meantime
        RefusingContentResolver.refuses = false;
        final Closeable transfer = access.keep(DOCUMENT, READ);
        RefusingContentResolver.refuses = true;
        transfer.close();
    }

    private Set<Uri> kept() {
        return contentResolver.getPersistedUriPermissions().stream()
                .map(UriPermission::getUri).collect(Collectors.toSet());
    }

    /** As with a provider that does not offer access that lasts, or has withdrawn it. */
    @Implements(ContentResolver.class)
    public static class RefusingContentResolver extends ShadowContentResolver {

        static boolean refuses;

        @Implementation
        @Override
        protected void takePersistableUriPermission(Uri uri, int modeFlags) {
            if (refuses) {
                throw new SecurityException("no persistable permission grants found");
            }
            super.takePersistableUriPermission(uri, modeFlags);
        }

        @Implementation
        @Override
        protected void releasePersistableUriPermission(Uri uri, int modeFlags) {
            if (refuses) {
                throw new SecurityException("no permission grants found");
            }
            super.releasePersistableUriPermission(uri, modeFlags);
        }
    }
}
