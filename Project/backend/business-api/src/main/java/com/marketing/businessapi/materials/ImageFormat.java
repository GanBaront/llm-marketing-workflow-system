package com.marketing.businessapi.materials;

public enum ImageFormat {
    JPEG("jpg", "image/jpeg"), PNG("png", "image/png"),
    GIF("gif", "image/gif"), WEBP("webp", "image/webp");

    private final String extension;
    private final String mime;

    ImageFormat(String extension, String mime) {
        this.extension = extension;
        this.mime = mime;
    }

    public String extension() { return extension; }
    public String mime() { return mime; }

    public static ImageFormat detect(byte[] b) {
        if (b.length > 2 && (b[0] & 255) == 255 && (b[1] & 255) == 216) return JPEG;
        if (b.length > 8 && (b[0] & 255) == 137 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return PNG;
        if (b.length > 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F') return GIF;
        if (b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return WEBP;
        return null;
    }
}
