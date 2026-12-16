package com.mailssenger.mail;

import java.util.ArrayList;
import java.util.List;

/**
 * A message composed by the user and waiting to be sent through SMTP.
 * Address lists are comma-separated header values (for example
 * {@code "Alice <alice@example.com>, bob@example.com"}).
 */
public class OutgoingMail {

    public String to = "";
    public String cc = "";
    public String bcc = "";
    public String subject = "";
    public String body = "";
    /** RFC Message-ID of the message this is a reply to, or empty. */
    public String inReplyTo = "";
    /** RFC References header value for threading, or empty. */
    public String references = "";
    public final List<Attachment> attachments = new ArrayList<>();

    public static class Attachment {
        public String name;
        public String mimeType;
        public byte[] data;

        public Attachment() {
        }

        public Attachment(String name, String mimeType, byte[] data) {
            this.name = name;
            this.mimeType = mimeType;
            this.data = data;
        }
    }
}
