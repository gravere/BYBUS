package com.lody.virtual.client.automation;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** Single-file publication between the guest and the host (different processes and locks). */
final class GuestExchangeFile {
    private GuestExchangeFile() {}

    static void publish(File directory, String name, byte[] bytes) throws IOException {
        // On Android 8–10 AtomicFile renames the old file to .bak and writes into the
        // public name. A concurrent reader can see absence, half a JSON object, or
        // even restore the backup. Only publish the complete, closed file.
        File next = File.createTempFile("." + name + "-", ".swap", directory);
        boolean committed = false;
        try {
            try (FileOutputStream out = new FileOutputStream(next)) {
                out.write(bytes);
                out.getFD().sync();
            }
            Files.move(next.toPath(), new File(directory, name).toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            committed = true;
        } finally {
            if (!committed) next.delete();
        }
    }
}
