/*  Copyright (C) 2024-2025 Gadgetbridge contributors

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.service.devices.polar.sync;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

/**
 * Builds the gzipped tar a Polar watch expects at {@code /SYNCPART.TGZ?CID=<uuid>}.
 *
 * <p>Polar Flow ends a sync by pushing one of these — 78 files in the captured session, including a
 * {@code DELETE} manifest listing on-device paths to remove. The watch appears to treat that push as
 * the phone's half of the exchange.
 *
 * <p>Written by hand because the project carries no tar library, and the format needed here is
 * small: ustar headers, 512-byte blocks, two zero blocks to close.
 *
 * <p><b>Deliberately conservative.</b> {@link #minimal()} produces an archive whose {@code DELETE}
 * manifest is empty and which carries no data files, so applying it cannot remove or overwrite
 * anything on the watch. Adding entries is possible but is a separate decision.
 *
 * <p>It also reads the archive the watch answers to {@code GET /SYNCALL.TGZ}
 * ({@link #extract}) and decides what a sync may then ask the watch to delete
 * ({@link #consumedPaths}).
 */
public final class PolarSyncArchive {
    private static final Logger LOG = LoggerFactory.getLogger(PolarSyncArchive.class);

    public static final String DELETE_MANIFEST = "DELETE";
    private static final int BLOCK = 512;
    private static final String FILE_MODE = "0100644";
    private static final String DIR_MODE = "0040755";

    private static final byte[] DIRECTORY = null;

    private final Map<String, byte[]> entries = new LinkedHashMap<>();
    private long mtimeSeconds;

    public static PolarSyncArchive minimal() {
        final PolarSyncArchive archive = new PolarSyncArchive();
        archive.add(DELETE_MANIFEST, new byte[0]);
        return archive;
    }

    public PolarSyncArchive add(final String path, final byte[] content) {
        entries.put(path, content != null ? content : new byte[0]);
        return this;
    }

    public PolarSyncArchive addDirectory(final String path) {
        entries.put(path.endsWith("/") ? path : path + "/", DIRECTORY);
        return this;
    }

    public PolarSyncArchive mtime(final long epochSeconds) {
        this.mtimeSeconds = epochSeconds;
        return this;
    }

    public java.util.Set<String> names() {
        return entries.keySet();
    }

    public byte[] build() throws IOException {
        final ByteArrayOutputStream tar = new ByteArrayOutputStream();
        for (final Map.Entry<String, byte[]> entry : entries.entrySet()) {
            writeEntry(tar, entry.getKey(), entry.getValue());
        }
        tar.write(new byte[BLOCK * 2]);

        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(tar.toByteArray());
        }
        return out.toByteArray();
    }

    private void writeEntry(final ByteArrayOutputStream tar, final String name,
                            final byte[] content) throws IOException {
        final boolean directory = content == DIRECTORY;
        final int size = directory ? 0 : content.length;
        final byte[] header = new byte[BLOCK];
        
        if (name.getBytes(StandardCharsets.US_ASCII).length > 99) {
            throw new IOException("Path too long for a tar header: " + name);
        }
        putBytes(header, 0, name, 100);
        putField(header, 100, directory ? DIR_MODE : FILE_MODE, 8);
        putField(header, 108, "0000000", 8);
        putField(header, 116, "0000000", 8);
        putField(header, 124, octal(size, 11), 12);
        putField(header, 136, octal(mtimeSeconds, 11), 12);
        for (int i = 148; i < 156; i++) {
            header[i] = ' ';
        }
        header[156] = (byte) (directory ? '5' : '0');
        putBytes(header, 257, "ustar", 6);
        header[263] = '0';
        header[264] = '0';
        putField(header, 329, "0000000", 8);
        putField(header, 337, "0000000", 8);

        int checksum = 0;
        for (final byte b : header) {
            checksum += b & 0xFF;
        }
        putBytes(header, 148, octal(checksum, 6), 7);
        header[154] = 0;
        header[155] = ' ';

        tar.write(header);
        if (directory) {
            return;
        }
        tar.write(content);
        final int padding = (BLOCK - (content.length % BLOCK)) % BLOCK;
        if (padding > 0) {
            tar.write(new byte[padding]);
        }
    }

    private static void putField(final byte[] target, final int offset, final String value,
                                final int length) {
        putBytes(target, offset, value, length);
        target[offset + length - 1] = ' ';
    }

    private static void putBytes(final byte[] target, final int offset, final String value,
                                 final int length) {
        final byte[] raw = value.getBytes(StandardCharsets.US_ASCII);
        final int n = Math.min(raw.length, length - 1);
        System.arraycopy(raw, 0, target, offset, n);
    }

    public static java.util.List<String> listEntries(final byte[] gzipped) {
        final java.util.List<String> names = new java.util.ArrayList<>();
        final byte[] tar;
        try {
            tar = gunzip(gzipped);
        } catch (final Exception e) {
            names.add("<not a gzip archive: " + e.getMessage() + ">");
            return names;
        }
        for (final Entry entry : walk(tar, names)) {
            names.add(entry.name + " (" + entry.size + ")");
        }
        return names;
    }

    public static java.util.Set<String> filePaths(final byte[] gzipped) throws IOException {
        final java.util.List<String> problems = new java.util.ArrayList<>();
        final java.util.List<Entry> entries = walk(gunzip(gzipped), problems);
        if (!problems.isEmpty()) {
            throw new IOException("Unreadable archive: " + problems);
        }
        final java.util.Set<String> paths = new java.util.HashSet<>();
        for (final Entry entry : entries) {
            if (!entry.name.endsWith("/")) {
                paths.add(entry.name);
            }
        }
        return paths;
    }

    public static Map<String, byte[]> extract(final byte[] gzipped) {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        final byte[] tar;
        try {
            tar = gunzip(gzipped);
        } catch (final Exception e) {
            LOG.warn("Not a readable gzip archive: {}", e.getMessage());
            return files;
        }
        for (final Entry entry : walk(tar, null)) {
            if (entry.name.endsWith("/") || entry.size == 0) {
                continue;
            }
            final int end = (int) Math.min(entry.offset + entry.size, tar.length);
            if (end <= entry.offset) {
                continue;
            }
            files.put(entry.name, java.util.Arrays.copyOfRange(tar, entry.offset, end));
        }
        return files;
    }

    /** One tar entry: where its content starts, and how long it is. */
    private static final class Entry {
        final String name;
        final long size;
        final int offset;

        Entry(final String name, final long size, final int offset) {
            this.name = name;
            this.size = size;
            this.offset = offset;
        }
    }

    private static java.util.List<Entry> walk(final byte[] tar,
                                              final java.util.List<String> problems) {
        final java.util.List<Entry> entries = new java.util.ArrayList<>();
        int offset = 0;
        while (offset + BLOCK <= tar.length) {
            final String shortName = readString(tar, offset, 100);
            if (shortName.isEmpty()) {
                break;  // the zero block that closes the archive
            }
            // POSIX ustar keeps the head of a long path in its own field; ignoring it would file
            // the entry under the tail of its name. Only for the exact POSIX magic "ustar\0": the
            // watch writes old-style headers with no magic at all, and GNU tar's "ustar " puts
            // other data where the prefix would be.
            final boolean posix = tar.length >= offset + 263
                    && "ustar".equals(readString(tar, offset + 257, 6)) && tar[offset + 262] == 0;
            final String prefix = posix ? readString(tar, offset + 345, 155) : "";
            final String name = prefix.isEmpty() ? shortName : prefix + "/" + shortName;
            final long size;
            try {
                size = Long.parseLong(readString(tar, offset + 124, 12).trim(), 8);
            } catch (final NumberFormatException e) {
                if (problems != null) {
                    problems.add("<unreadable size for " + name + ">");
                }
                break;
            }
            // A size the archive cannot hold would wrap the offset or stop it advancing — an
            // endless loop for a method that promises never to fail.
            if (size < 0 || size > tar.length - offset - BLOCK) {
                if (problems != null) {
                    problems.add("<size " + size + " out of range for " + name + ">");
                }
                break;
            }
            entries.add(new Entry(name, size, offset + BLOCK));
            // Header block, then the content rounded up to a whole number of blocks.
            offset += BLOCK + (int) (((size + BLOCK - 1) / BLOCK) * BLOCK);
        }
        return entries;
    }

    private static byte[] gunzip(final byte[] gzipped) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (java.util.zip.GZIPInputStream in = new java.util.zip.GZIPInputStream(
                new java.io.ByteArrayInputStream(gzipped))) {
            final byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
        return out.toByteArray();
    }

    /**
     * Paths from the archive that sit in the watch's outgoing queue.
     *
     * <p>The watch queues items it wants the phone to take under {@code SYNCOUT/}. Polar Flow's
     * closing push lists exactly those in its {@code DELETE} manifest — it is an acknowledgement,
     * "I have taken these, you may drop them". While they remain, the watch keeps considering the
     * sync unfinished.
     *
     * @return absolute paths, ready for a DELETE manifest
     */
    public static java.util.List<String> outgoingPaths(final byte[] gzipped) {
        final java.util.List<String> paths = new java.util.ArrayList<>();
        for (final String entry : listEntries(gzipped)) {
            // listEntries formats as "name (size)".
            final int paren = entry.lastIndexOf(" (");
            final String name = paren > 0 ? entry.substring(0, paren) : entry;
            // Files only: a name ending in a slash is the directory entry for the queue itself, and
            // acknowledging an item must not ask the watch to drop the queue it puts them in.
            if (name.startsWith("SYNCOUT/") && !name.endsWith("/")) {
                paths.add("/" + name);
            }
        }
        return paths;
    }

    /** {@code U/0/AUTOS/AUTOS007.BPB} — the numbered files, never {@code AUTOSTMP.BPB}. */
    private static final java.util.regex.Pattern AUTOS_FILE =
            java.util.regex.Pattern.compile("U/0/AUTOS/AUTOS\\d+\\.BPB");
    /** Any entry inside a dated day directory, capturing the date and the rest of the path. */
    private static final java.util.regex.Pattern DAY_ENTRY =
            java.util.regex.Pattern.compile("U/0/(\\d{8})/(.*)");

 /**
     * Paths for the DELETE manifest, once the archive is saved:
     * <ul>
     *   <li>{@code /SYNCOUT/<item>}
     *   <li>{@code /U/0/AUTOS/AUTOS<n>.BPB}, never {@code AUTOSTMP.BPB}
     *   <li>{@code /U/0/<yyyyMMdd>/<file>}: each file of a finished day, never the day directory
     *   <li>{@code /U/0/<yyyyMMdd>/}: a finished day an earlier sync left empty
     * </ul>
     * A day is finished when older than yesterday, counted from the earlier of {@code snapshotDay}
     * and the newest day in the archive.
     *
     * @param snapshotDay the phone's date when the archive was requested, {@code yyyyMMdd}
     * @param keepExercises a workout is being recorded: keep every {@code E/} file
     */
    public static java.util.List<String> consumedPaths(final byte[] gzipped, final String snapshotDay,
                                                       final boolean keepExercises) {
        final java.util.List<String> paths = new java.util.ArrayList<>(outgoingPaths(gzipped));
        if (previousDay(snapshotDay) == null) {
            return paths;
        }
        final java.util.List<String> names = new java.util.ArrayList<>();
        String newestDay = null;
        for (final String entry : listEntries(gzipped)) {
            final int paren = entry.lastIndexOf(" (");
            final String name = paren > 0 ? entry.substring(0, paren) : entry;
            names.add(name);
            final java.util.regex.Matcher day = DAY_ENTRY.matcher(name);
            if (day.matches() && (newestDay == null || day.group(1).compareTo(newestDay) > 0)) {
                newestDay = day.group(1);
            }
        }
        final String watchToday = newestDay != null && newestDay.compareTo(snapshotDay) < 0
                ? newestDay : snapshotDay;
        final String keepFrom = previousDay(watchToday);
        if (keepFrom == null) {
            return paths;
        }

        final java.util.Set<String> daysWithFiles = new java.util.HashSet<>();
        final java.util.Set<String> finishedDays = new java.util.TreeSet<>();
        for (final String name : names) {
            if (AUTOS_FILE.matcher(name).matches()) {
                paths.add("/" + name);
                continue;
            }
            final java.util.regex.Matcher day = DAY_ENTRY.matcher(name);
            if (!day.matches()) {
                continue;
            }
            final String date = day.group(1);
            final boolean isFile = !name.endsWith("/");
            if (isFile) {
                daysWithFiles.add(date);
            }
            if (date.compareTo(keepFrom) >= 0) {
                continue;
            }
            finishedDays.add(date);
            if (isFile && !(keepExercises && day.group(2).startsWith("E/"))) {
                paths.add("/" + name);
            }
        }
        for (final String date : finishedDays) {
            if (!daysWithFiles.contains(date)) {
                paths.add("/U/0/" + date + "/");
            }
        }
        return paths;
    }

    static String previousDay(final String day) {
        if (day == null || !day.matches("\\d{8}")) {
            return null;
        }
        final java.util.Calendar cal = java.util.Calendar.getInstance(
                java.util.TimeZone.getTimeZone("UTC"), java.util.Locale.ROOT);
        cal.clear();
        cal.setLenient(false);
        try {
            cal.set(Integer.parseInt(day.substring(0, 4)), Integer.parseInt(day.substring(4, 6)) - 1,
                    Integer.parseInt(day.substring(6, 8)));
            cal.add(java.util.Calendar.DAY_OF_MONTH, -1);
            return String.format(java.util.Locale.ROOT, "%04d%02d%02d",
                    cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1,
                    cal.get(java.util.Calendar.DAY_OF_MONTH));
        } catch (final IllegalArgumentException e) {
            return null;
        }
    }

    public static byte[] deleteManifest(final java.util.List<String> paths) {
        final StringBuilder sb = new StringBuilder();
        for (final String path : paths) {
            sb.append(path).append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String readString(final byte[] data, final int offset, final int length) {
        int end = offset;
        final int limit = Math.min(offset + length, data.length);
        while (end < limit && data[end] != 0) {
            end++;
        }
        return new String(data, offset, end - offset, StandardCharsets.US_ASCII);
    }

    private static String octal(final long value, final int digits) {
        final StringBuilder sb = new StringBuilder(Long.toOctalString(value));
        while (sb.length() < digits) {
            sb.insert(0, '0');
        }
        return sb.toString();
    }
}
