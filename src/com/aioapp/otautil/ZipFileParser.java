package com.aioapp.otautil;

import android.util.Log;
import java.io.File;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Scanner;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class ZipFileParser {
    private static final String TAG = "ZipFileParser";
    private static final int CENTRAL_DIR_HEADER_SIGNATURE = 0x02014b50;
    private static final int LOCAL_HEADER_SIGNATURE = 0x04034b50;

    public static class OtaUpdateInfo {
        public String payloadPath;
        public long offset;
        public long size;
        public String[] headers;

        public OtaUpdateInfo(String path, long off, long sz, String[] head) {
            this.payloadPath = path; this.offset = off; this.size = sz; this.headers = head;
        }
    }

    public static OtaUpdateInfo parse(String zipFilePath) {
        try (RandomAccessFile raf = new RandomAccessFile(zipFilePath, "r");
             ZipFile zipFile = new ZipFile(zipFilePath)) {

            // Find payload.bin offset via Central Directory
            long eocdOffset = findEocdOffset(raf);
            raf.seek(eocdOffset + 16);
            long centralDirOffset = Integer.reverseBytes(raf.readInt()) & 0xFFFFFFFFL;
            raf.seek(centralDirOffset);

            long localHeaderOffset = -1;
            while (raf.getFilePointer() < eocdOffset) {
                if (Integer.reverseBytes(raf.readInt()) != CENTRAL_DIR_HEADER_SIGNATURE) break;
                raf.skipBytes(24);
                int fnLen = Short.reverseBytes(raf.readShort()) & 0xFFFF;
                int efLen = Short.reverseBytes(raf.readShort()) & 0xFFFF;
                int fcLen = Short.reverseBytes(raf.readShort()) & 0xFFFF;
                raf.skipBytes(8);
                localHeaderOffset = Integer.reverseBytes(raf.readInt()) & 0xFFFFFFFFL;

                byte[] fileName = new byte[fnLen];
                raf.readFully(fileName);
                if (new String(fileName).equals("payload.bin")) break;
                raf.skipBytes(efLen + fcLen);
            }

            // Calculate actual payload data offset
            raf.seek(localHeaderOffset);
            if (Integer.reverseBytes(raf.readInt()) != LOCAL_HEADER_SIGNATURE) return null;
            raf.skipBytes(22);
            int fnLenL = Short.reverseBytes(raf.readShort()) & 0xFFFF;
            int efLenL = Short.reverseBytes(raf.readShort()) & 0xFFFF;
            long payloadOffset = localHeaderOffset + 30 + fnLenL + efLenL;

            // Extract headers from payload_properties.txt
            ZipEntry propEntry = zipFile.getEntry("payload_properties.txt");
            StringBuilder sb = new StringBuilder();
            try (InputStream is = zipFile.getInputStream(propEntry); Scanner s = new Scanner(is)) {
                while (s.hasNextLine()) sb.append(s.nextLine()).append(",");
            }
            String[] headers = sb.toString().split(",");
            long payloadSize = zipFile.getEntry("payload.bin").getSize();

            return new OtaUpdateInfo("file://" + zipFilePath, payloadOffset, payloadSize, headers);

        } catch (Exception e) {
            Log.e(TAG, "Parsing failed", e);
            return null;
        }
    }

    private static long findEocdOffset(RandomAccessFile raf) throws Exception {
        byte[] buffer = new byte[4096];
        long pos = raf.length() - 22;
        raf.seek(pos);
        raf.readFully(buffer, 0, 22);
        // Simplified EOCD search for this context
        return pos; 
    }
}