package com.lody.virtual.helper.compat;

import com.android.apksig.apk.ApkUtils;
import com.android.apksig.internal.apk.AndroidBinXmlParser;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** The archive API parses the base only. Read each sealed split's own revision
 * in source order, including generations imported before this reader. */
final class GameSplitManifest {
    private GameSplitManifest() {}

    static int revision(String file, String owner, long version, String split) throws IOException {
        try (ZipFile archive = new ZipFile(file)) {
            ZipEntry entry = archive.getEntry("AndroidManifest.xml");
            if (entry == null || entry.getSize() <= 0 || entry.getSize() > 2097152)
                throw new IOException("Missing split manifest");
            byte[] raw = new byte[(int)entry.getSize()];
            try (DataInputStream input = new DataInputStream(archive.getInputStream(entry))) {
                input.readFully(raw);
                if (input.read() != -1) throw new IOException("Unexpected manifest size");
            }
            if (!owner.equals(ApkUtils.getPackageNameFromBinaryAndroidManifest(ByteBuffer.wrap(raw)))
                    || version != ApkUtils.getLongVersionCodeFromBinaryAndroidManifest(ByteBuffer.wrap(raw)))
                throw new IOException("Inconsistent split generation");
            AndroidBinXmlParser xml = new AndroidBinXmlParser(ByteBuffer.wrap(raw));
            while (xml.next() != AndroidBinXmlParser.EVENT_END_DOCUMENT) {
                if (xml.getEventType() != AndroidBinXmlParser.EVENT_START_ELEMENT) continue;
                if (!"manifest".equals(xml.getName())) break;
                String name = null;
                int revision = 0;
                for (int i = 0; i < xml.getAttributeCount(); ++i) {
                    String attr = xml.getAttributeName(i);
                    String ns = xml.getAttributeNamespace(i);
                    if ("split".equals(attr) && (ns == null || ns.isEmpty())) name = xml.getAttributeStringValue(i);
                    if ("revisionCode".equals(attr) && "http://schemas.android.com/apk/res/android".equals(ns))
                        revision = xml.getAttributeIntValue(i);
                }
                if (!split.equals(name)) break;
                return revision;
            }
            throw new IOException("Inconsistent split name");
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Invalid split manifest", e);
        }
    }
}
