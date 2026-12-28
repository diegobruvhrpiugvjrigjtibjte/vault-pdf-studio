package com.vaultsemplice.pdfstudio;

import android.graphics.Bitmap;

/** A picture added by hand: the file and how it looks. */
record Asset(byte[] bytes, Bitmap look) { }
