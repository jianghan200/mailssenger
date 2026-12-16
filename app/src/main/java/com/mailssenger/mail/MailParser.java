package com.mailssenger.mail;

import com.mailssenger.model.AttachmentInfo;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import javax.mail.Address;
import javax.mail.MessagingException;
import javax.mail.Multipart;
import javax.mail.Part;
import javax.mail.internet.ContentType;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeUtility;

/**
 * Pure-Java helpers that turn JavaMail {@link Part}s and address headers into
 * the plain values stored by the app. No Android classes are used here, which
 * keeps this logic testable against GreenMail on the JVM.
 */
public final class MailParser {

    private MailParser() {
    }

    public static final class ParsedContent {
        public String plain = "";
        public String html = "";
        public final List<AttachmentInfo> attachments = new ArrayList<>();
    }

    /** Extract text/plain, text/html and attachment metadata from a message tree. */
    public static ParsedContent parseContent(Part part) throws Exception {
        ParsedContent content = new ParsedContent();
        collect(part, content);
        return content;
    }

    private static void collect(Part part, ParsedContent out) throws Exception {
        if (part == null) {
            return;
        }
        String disposition = null;
        try {
            disposition = part.getDisposition();
        } catch (Exception ignored) {
            // Malformed header: treat as inline.
        }

        if (isMime(part, "multipart/*")) {
            Object value = contentOrNull(part);
            if (value instanceof Multipart) {
                Multipart multipart = (Multipart) value;
                for (int i = 0; i < multipart.getCount(); i++) {
                    try {
                        collect(multipart.getBodyPart(i), out);
                    } catch (Exception ignored) {
                        // Skip a malformed nested part rather than dropping the whole mail.
                    }
                }
            }
            return;
        }
        if (isMime(part, "message/rfc822") && !isAttachmentLeaf(part, disposition)) {
            // An inline encapsulated message contributes its own body; an
            // attached .eml file is a leaf attachment handled below.
            Object value = contentOrNull(part);
            if (value instanceof Part) {
                collect((Part) value, out);
                return;
            }
        }

        if (!isAttachmentLeaf(part, disposition)) {
            boolean isPlain = isMime(part, "text/plain");
            boolean isHtml = isMime(part, "text/html");
            if (isPlain || isHtml) {
                String text = safeReadText(part);
                if (isPlain) {
                    out.plain = join(out.plain, text);
                } else {
                    out.html = join(out.html, text);
                }
                return;
            }
        }

        AttachmentInfo info = new AttachmentInfo();
        info.index = out.attachments.size();
        info.name = attachmentName(part, info.index);
        info.mimeType = baseMime(part);
        try {
            info.size = part.getSize();
        } catch (Exception ignored) {
            info.size = -1;
        }
        out.attachments.add(info);
    }

    /**
     * True for leaves that are files rather than displayable message bodies:
     * explicit attachments, anything carrying a filename, and non-text parts.
     * Inline {@code message/rfc822} without a filename is traversed instead.
     */
    private static boolean isAttachmentLeaf(Part part, String disposition) {
        if (Part.ATTACHMENT.equalsIgnoreCase(disposition)) {
            return true;
        }
        if (hasFileName(part)) {
            return true;
        }
        if (isMime(part, "text/plain") || isMime(part, "text/html")) {
            return false;
        }
        if (isMime(part, "message/rfc822")) {
            return false;
        }
        return true;
    }

    private static boolean hasFileName(Part part) {
        try {
            String name = part.getFileName();
            return name != null && !name.trim().isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Reads the bytes of the attachment with the given traversal index. The
     * index must match the order used by {@link #parseContent(Part)}.
     */
    public static OutgoingMail.Attachment extractAttachment(Part root, int targetIndex) throws Exception {
        int[] counter = new int[]{0};
        return findAttachment(root, counter, targetIndex);
    }

    private static OutgoingMail.Attachment findAttachment(Part part, int[] counter, int target)
            throws Exception {
        if (part == null) {
            return null;
        }
        String disposition = null;
        try {
            disposition = part.getDisposition();
        } catch (Exception ignored) {
        }
        if (isMime(part, "multipart/*")) {
            Object value = contentOrNull(part);
            if (value instanceof Multipart) {
                Multipart multipart = (Multipart) value;
                for (int i = 0; i < multipart.getCount(); i++) {
                    try {
                        OutgoingMail.Attachment found = findAttachment(multipart.getBodyPart(i), counter, target);
                        if (found != null) {
                            return found;
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
            return null;
        }
        if (isMime(part, "message/rfc822") && !isAttachmentLeaf(part, disposition)) {
            Object value = contentOrNull(part);
            if (value instanceof Part) {
                return findAttachment((Part) value, counter, target);
            }
        }
        if (!isAttachmentLeaf(part, disposition)) {
            return null;
        }
        int index = counter[0]++;
        if (index != target) {
            return null;
        }
        OutgoingMail.Attachment attachment = new OutgoingMail.Attachment();
        attachment.name = attachmentName(part, index);
        attachment.mimeType = baseMime(part);
        attachment.data = readBytes(part);
        return attachment;
    }

    private static byte[] readBytes(Part part) throws Exception {
        InputStream in = part.getInputStream();
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static Object contentOrNull(Part part) {
        try {
            return part.getContent();
        } catch (Exception e) {
            return null;
        }
    }

    private static String safeReadText(Part part) {
        try {
            Object value = part.getContent();
            if (value instanceof String) {
                return (String) value;
            }
            if (value instanceof Reader) {
                Reader reader = (Reader) value;
                StringWriter writer = new StringWriter();
                char[] buffer = new char[4096];
                int read;
                while ((read = reader.read(buffer)) != -1) {
                    writer.write(buffer, 0, read);
                }
                return writer.toString();
            }
            if (value instanceof byte[]) {
                return new String((byte[]) value, charsetOf(part));
            }
            if (value instanceof InputStream) {
                return readStream((InputStream) value, charsetOf(part));
            }
        } catch (Exception ignored) {
            // Fall through and decode the stream ourselves (handles unknown charsets).
        }
        try {
            return readStream(part.getInputStream(), charsetOf(part));
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String readStream(InputStream in, Charset charset) throws Exception {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), charset);
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static Charset charsetOf(Part part) {
        try {
            ContentType type = new ContentType(part.getContentType());
            String charset = type.getParameter("charset");
            if (charset != null && !charset.trim().isEmpty()) {
                return Charset.forName(charset.trim());
            }
        } catch (Exception ignored) {
        }
        return StandardCharsets.UTF_8;
    }

    private static boolean isMime(Part part, String mime) {
        try {
            return part.isMimeType(mime);
        } catch (MessagingException e) {
            return false;
        }
    }

    private static String baseMime(Part part) {
        try {
            String contentType = part.getContentType();
            if (contentType != null) {
                int semi = contentType.indexOf(';');
                String base = (semi >= 0 ? contentType.substring(0, semi) : contentType).trim();
                if (!base.isEmpty()) {
                    return base.toLowerCase(java.util.Locale.ROOT);
                }
            }
        } catch (Exception ignored) {
        }
        return "application/octet-stream";
    }

    private static String attachmentName(Part part, int fallbackIndex) {
        try {
            String name = part.getFileName();
            if (name != null && !name.trim().isEmpty()) {
                name = decodeText(name).trim();
                name = name.replace('\\', '/');
                int slash = name.lastIndexOf('/');
                if (slash >= 0) {
                    name = name.substring(slash + 1);
                }
                if (!name.isEmpty()) {
                    return name;
                }
            }
        } catch (Exception ignored) {
        }
        return "attachment-" + (fallbackIndex + 1);
    }

    // ---------------------------------------------------------------------
    // Header and address helpers
    // ---------------------------------------------------------------------

    /** Decodes RFC 2047 encoded words, returning the input unchanged on failure. */
    public static String decodeText(String value) {
        if (value == null) {
            return "";
        }
        try {
            return MimeUtility.decodeText(value);
        } catch (Exception e) {
            return value;
        }
    }

    public static String displayAddress(Address address) {
        if (address == null) {
            return "";
        }
        if (address instanceof InternetAddress) {
            InternetAddress internet = (InternetAddress) address;
            String email = internet.getAddress() == null ? "" : internet.getAddress().trim();
            String personal = internet.getPersonal();
            personal = personal == null ? "" : decodeText(personal).trim();
            if (!personal.isEmpty() && !email.isEmpty()) {
                return personal + " <" + email + ">";
            }
            return !email.isEmpty() ? email : personal;
        }
        return address.toString() == null ? "" : address.toString();
    }

    public static String displayAddresses(Address[] addresses) {
        if (addresses == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (Address address : addresses) {
            String display = displayAddress(address);
            if (display.isEmpty()) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(", ");
            }
            builder.append(display);
        }
        return builder.toString();
    }

    public static String addressOnly(Address address) {
        if (address == null) {
            return "";
        }
        if (address instanceof InternetAddress) {
            String email = ((InternetAddress) address).getAddress();
            return email == null ? "" : email.trim();
        }
        String text = address.toString();
        return text == null ? "" : text.trim();
    }

    /**
     * First address that is not the mailbox owner, or an empty string if every
     * address is the owner. Callers decide how to fall back to self.
     */
    public static String firstNonSelfAddress(Address[] addresses, String selfEmail) {
        if (addresses == null) {
            return "";
        }
        for (Address address : addresses) {
            String email = addressOnly(address);
            if (email.isEmpty()) {
                continue;
            }
            if (selfEmail == null || !email.equalsIgnoreCase(selfEmail.trim())) {
                return email;
            }
        }
        return "";
    }

    public static boolean isSelf(Address[] addresses, String selfEmail) {
        if (addresses == null || selfEmail == null) {
            return false;
        }
        for (Address address : addresses) {
            if (addressOnly(address).equalsIgnoreCase(selfEmail.trim())) {
                return true;
            }
        }
        return false;
    }

    public static String personalFor(Address[] addresses, String email) {
        if (addresses == null || email == null) {
            return "";
        }
        for (Address address : addresses) {
            if (addressOnly(address).equalsIgnoreCase(email) && address instanceof InternetAddress) {
                String personal = ((InternetAddress) address).getPersonal();
                return personal == null ? "" : decodeText(personal).trim();
            }
        }
        return "";
    }

    public static Address[] parseAddresses(String header) {
        if (header == null || header.trim().isEmpty()) {
            return new Address[0];
        }
        try {
            return InternetAddress.parse(header, false);
        } catch (Exception e) {
            return new Address[0];
        }
    }

    public static String firstAddress(String header) {
        return firstNonSelfAddress(parseAddresses(header), null);
    }

    public static String firstNonSelfAddress(String header, String selfEmail) {
        return firstNonSelfAddress(parseAddresses(header), selfEmail);
    }

    public static String personalForRecipient(String header, String email) {
        return personalFor(parseAddresses(header), email);
    }

    /** Chooses the To recipient (if not self), then a Cc recipient, then any address. */
    public static String primaryRecipient(String toHeader, String ccHeader, String selfEmail) {
        Address[] to = parseAddresses(toHeader);
        String friend = firstNonSelfAddress(to, selfEmail);
        if (!friend.isEmpty()) {
            return friend;
        }
        Address[] cc = parseAddresses(ccHeader);
        friend = firstNonSelfAddress(cc, selfEmail);
        if (!friend.isEmpty()) {
            return friend;
        }
        String first = firstNonSelfAddress(to, null);
        return !first.isEmpty() ? first : firstNonSelfAddress(cc, null);
    }

    /** Normalizes a Message-ID header: trims and keeps the first whitespace-delimited token. */
    public static String normalizeMessageId(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        String[] parts = trimmed.split("\\s+");
        return parts.length > 0 ? parts[0].trim() : "";
    }

    /** Builds a References value for a reply, avoiding duplicate entries. */
    public static String buildReferences(String originalReferences, String originalMessageId) {
        String refs = originalReferences == null ? "" : originalReferences.trim();
        String id = originalMessageId == null ? "" : originalMessageId.trim();
        if (id.isEmpty()) {
            return refs;
        }
        if (!refs.isEmpty() && (refs.equals(id) || refs.contains(" " + id + " ") || refs.endsWith(" " + id))) {
            return refs;
        }
        return refs.isEmpty() ? id : refs + " " + id;
    }

    private static String join(String existing, String addition) {
        if (addition == null || addition.isEmpty()) {
            return existing == null ? "" : existing;
        }
        if (existing == null || existing.isEmpty()) {
            return addition;
        }
        return existing + "\n" + addition;
    }
}
