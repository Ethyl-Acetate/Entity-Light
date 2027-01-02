// `SavedLight.java`: Reads the block light directly from the files of a closed world
package com.entitylight.selftest;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.InflaterInputStream;

final class SavedLight {
    /**
     * Get the saved light level of a block in the overworld
     */
    static int get(int x, int y, int z) throws Exception {
        File file = findRegion("r." + (x >> 9) + "." + (z >> 9) + ".mca");
        long offset;
        try (RandomAccessFile region = new RandomAccessFile(file, "r")) {
            region.seek(4 * ((x >> 4 & 31) + (z >> 4 & 31) * 32));
            // The position in sectors of 4096 bytes, followed by one byte with the number of sectors
            offset = (long) (region.readInt() >>> 8) * 4096;
        }
        if (offset == 0) {
            throw new FileNotFoundException("The chunk was not saved.");
        }

        try (DataInputStream input = new DataInputStream(new FileInputStream(file))) {
            input.skipBytes((int) offset);
            input.readInt();
            if (input.readByte() != 2) {
                throw new IllegalStateException("The chunk uses an unknown compression.");
            }
            byte[] light = Game.readBlockLight(new DataInputStream(new BufferedInputStream(new InflaterInputStream(input))), y >> 4);
            // Completely dark sections are not saved
            if (light == null || light.length == 0) {
                return 0;
            }
            int index = (y & 15) << 8 | (z & 15) << 4 | x & 15;
            return light[index >> 1] >> 4 * (index & 1) & 15;
        }
    }

    /**
     * Find the region file of the overworld, its folder depends on the version
     */
    private static File findRegion(String name) throws Exception {
        try (Stream<Path> files = Files.walk(new File("saves", Game.WORLD).toPath())) {
            List<Path> found = files.filter(path -> path.getFileName().toString().equals(name) && path.getParent().endsWith("region") &&
                    !path.toString().contains("DIM") && !path.toString().contains("the_")).collect(Collectors.toList());
            if (found.size() != 1) {
                throw new FileNotFoundException("Expected one region file, but found " + found + ".");
            }
            return found.get(0).toFile();
        }
    }
}
