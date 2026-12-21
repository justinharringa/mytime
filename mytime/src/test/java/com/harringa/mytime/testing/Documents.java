package com.harringa.mytime.testing;

import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.net.Uri;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/** Documents of a documents provider, for the content resolver to open. */
public final class Documents {

    private Documents() {
    }

    /**
     * Makes {@code address} a document that can be written and read back, and returns what is
     * written to it. An export reads its document back when it has written it.
     */
    public static ByteArrayOutputStream writable(Context context, Uri address) {
        final ByteArrayOutputStream document = new ByteArrayOutputStream();
        shadowOf(context.getContentResolver()).registerOutputStream(address, document);
        shadowOf(context.getContentResolver())
                .registerInputStreamSupplier(address, () -> new ByteArrayInputStream(document.toByteArray()));
        return document;
    }
}
