package com.mailssenger.mail;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.mailssenger.model.AttachmentInfo;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import javax.activation.DataHandler;
import javax.mail.Address;
import javax.mail.Session;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeBodyPart;
import javax.mail.internet.MimeMessage;
import javax.mail.internet.MimeMultipart;
import javax.mail.internet.MimeUtility;
import javax.mail.util.ByteArrayDataSource;

public class MailParserTest {

    @Test
    public void addressHelpersHandleDisplayNamesAndSelfExclusion() throws Exception {
        Address[] addresses = InternetAddress.parse("Bob Smith <bob@example.com>, alice@example.com, carol@example.com");
        assertEquals("Bob Smith <bob@example.com>, alice@example.com, carol@example.com",
                MailParser.displayAddresses(addresses));
        assertEquals("bob@example.com", MailParser.addressOnly(addresses[0]));
        assertEquals("bob@example.com", MailParser.firstNonSelfAddress(addresses, "alice@example.com"));
        assertEquals("alice@example.com", MailParser.firstNonSelfAddress(addresses, "bob@example.com"));
        assertEquals("Bob Smith", MailParser.personalFor(addresses, "BOB@example.com"));
        assertTrue(MailParser.isSelf(addresses, "ALICE@example.com"));
        assertFalse(MailParser.isSelf(addresses, "dave@example.com"));

    }

    @Test
    public void primaryRecipientPrefersToWithoutSelfThenCc() {
        assertEquals("bob@example.com", MailParser.primaryRecipient(
                "alice@example.com, Bob <bob@example.com>", "carol@example.com", "alice@example.com"));
        assertEquals("carol@example.com", MailParser.primaryRecipient(
                "alice@example.com", "carol@example.com", "alice@example.com"));
        assertEquals("alice@example.com", MailParser.primaryRecipient(
                "alice@example.com", "", "alice@example.com"));
        assertEquals("", MailParser.primaryRecipient("", "", "alice@example.com"));
    }

    @Test
    public void messageIdAndReferencesAreNormalized() {
        assertEquals("<abc@example.com>", MailParser.normalizeMessageId("  <abc@example.com>  "));
        assertEquals("<abc@example.com>", MailParser.normalizeMessageId("<abc@example.com> <ignored>"));
        assertEquals("", MailParser.normalizeMessageId(null));

        assertEquals("<a@x>", MailParser.buildReferences("", "<a@x>"));
        assertEquals("<a@x> <b@x>", MailParser.buildReferences("<a@x>", "<b@x>"));
        assertEquals("<a@x> <b@x>", MailParser.buildReferences("<a@x> <b@x>", "<b@x>"));
        assertEquals("<a@x>", MailParser.buildReferences("<a@x>", ""));
    }

    @Test
    public void parsesMultipartAlternativePlusAttachment() throws Exception {
        MimeMessage message = buildMessage();
        MailParser.ParsedContent parsed = MailParser.parseContent(message);

        assertEquals("Simple text body", parsed.plain.trim());
        assertTrue(parsed.html.contains("<b>HTML</b> body"));
        assertEquals(1, parsed.attachments.size());
        AttachmentInfo info = parsed.attachments.get(0);
        assertEquals(0, info.index);
        assertEquals("notes.txt", info.name);
        assertEquals("text/plain", info.mimeType);

        OutgoingMail.Attachment attachment = MailParser.extractAttachment(message, 0);
        assertNotNull(attachment);
        assertEquals("notes.txt", attachment.name);
        assertArrayEquals("attachment bytes".getBytes(StandardCharsets.UTF_8), attachment.data);
    }

    @Test
    public void extractsEncodedChineseFilenameAndSecondAttachment() throws Exception {
        Session session = Session.getInstance(new Properties());
        MimeMessage message = new MimeMessage(session);
        message.setFrom(new InternetAddress("bob@example.com"));
        message.setSubject("Two files");
        MimeMultipart mixed = new MimeMultipart("mixed");

        MimeBodyPart text = new MimeBodyPart();
        text.setText("Body", "UTF-8");
        mixed.addBodyPart(text);

        MimeMultipart alternative = new MimeMultipart("alternative");
        MimeBodyPart plainPart = new MimeBodyPart();
        plainPart.setText("plain alternative", "UTF-8");
        alternative.addBodyPart(plainPart);
        MimeBodyPart htmlPart = new MimeBodyPart();
        htmlPart.setContent("<p>html alternative</p>", "text/html; charset=UTF-8");
        alternative.addBodyPart(htmlPart);
        MimeBodyPart altWrapper = new MimeBodyPart();
        altWrapper.setContent(alternative);
        mixed.addBodyPart(altWrapper);

        mixed.addBodyPart(attachment("第一份.txt", "text/plain", "one"));
        mixed.addBodyPart(attachment("second.bin", "application/octet-stream", "two"));
        message.setContent(mixed);
        message.saveChanges();

        MailParser.ParsedContent parsed = MailParser.parseContent(message);
        assertEquals("Body\nplain alternative", parsed.plain.trim());
        assertTrue(parsed.html.contains("html alternative"));
        assertEquals(2, parsed.attachments.size());
        assertEquals("第一份.txt", parsed.attachments.get(0).name);
        assertEquals("second.bin", parsed.attachments.get(1).name);
        assertEquals("application/octet-stream", parsed.attachments.get(1).mimeType);
        assertEquals(1, parsed.attachments.get(1).index);

        OutgoingMail.Attachment second = MailParser.extractAttachment(message, 1);
        assertArrayEquals("two".getBytes(StandardCharsets.UTF_8), second.data);
        assertEquals("second.bin", second.name);
    }

    private static MimeBodyPart attachment(String filename, String mime, String text) throws Exception {
        MimeBodyPart part = new MimeBodyPart();
        part.setDataHandler(new DataHandler(new ByteArrayDataSource(
                text.getBytes(StandardCharsets.UTF_8), mime)));
        part.setFileName(MimeUtility.encodeText(filename, "UTF-8", null));
        return part;
    }

    private static MimeMessage buildMessage() throws Exception {
        Session session = Session.getInstance(new Properties());
        MimeMessage message = new MimeMessage(session);
        message.setFrom(new InternetAddress("Bob Smith <bob@example.com>"));
        message.setRecipients(javax.mail.Message.RecipientType.TO, "Alice <alice@example.com>");
        message.setSubject("Test subject");
        message.setHeader("Message-ID", "<test-parser@example.com>");

        MimeMultipart mixed = new MimeMultipart("mixed");
        MimeMultipart alternative = new MimeMultipart("alternative");
        MimeBodyPart plain = new MimeBodyPart();
        plain.setText("Simple text body\n", "UTF-8");
        alternative.addBodyPart(plain);
        MimeBodyPart html = new MimeBodyPart();
        html.setContent("<p><b>HTML</b> body</p>", "text/html; charset=UTF-8");
        alternative.addBodyPart(html);

        MimeBodyPart alternativeWrapper = new MimeBodyPart();
        alternativeWrapper.setContent(alternative);
        mixed.addBodyPart(alternativeWrapper);
        mixed.addBodyPart(attachment("notes.txt", "text/plain", "attachment bytes"));
        message.setContent(mixed);
        message.saveChanges();
        return message;
    }

    @Test
    public void textFileWithFilenameIsAnAttachmentEvenWhenInline() throws Exception {
        Session session = Session.getInstance(new Properties());
        MimeMessage message = new MimeMessage(session);
        message.setFrom(new InternetAddress("bob@example.com"));
        message.setSubject("Inline filename");
        MimeMultipart mixed = new MimeMultipart("mixed");

        MimeBodyPart body = new MimeBodyPart();
        body.setText("Readable body", "UTF-8");
        mixed.addBodyPart(body);

        MimeBodyPart file = new MimeBodyPart();
        file.setText("file content", "UTF-8");
        file.setFileName("report.txt");
        file.setDisposition(javax.mail.Part.INLINE);
        mixed.addBodyPart(file);
        message.setContent(mixed);
        message.saveChanges();

        MailParser.ParsedContent parsed = MailParser.parseContent(message);
        assertEquals("Readable body", parsed.plain.trim());
        assertEquals(1, parsed.attachments.size());
        assertEquals("report.txt", parsed.attachments.get(0).name);
        assertEquals("text/plain", parsed.attachments.get(0).mimeType);
        OutgoingMail.Attachment attachment = MailParser.extractAttachment(message, 0);
        assertEquals("report.txt", attachment.name);
        assertArrayEquals("file content".getBytes(StandardCharsets.UTF_8), attachment.data);
    }

    @Test
    public void attachedRfc822MessageIsListedAndExtractable() throws Exception {
        Session session = Session.getInstance(new Properties());
        MimeMessage inner = new MimeMessage(session);
        inner.setFrom(new InternetAddress("carol@example.com"));
        inner.setRecipients(javax.mail.Message.RecipientType.TO, "bob@example.com");
        inner.setSubject("Forwarded original");
        inner.setText("Original text", "UTF-8");
        inner.saveChanges();
        ByteArrayOutputStream innerBytes = new ByteArrayOutputStream();
        inner.writeTo(innerBytes);

        MimeMessage outer = new MimeMessage(session);
        outer.setFrom(new InternetAddress("bob@example.com"));
        outer.setSubject("See attached");
        MimeMultipart mixed = new MimeMultipart("mixed");
        MimeBodyPart body = new MimeBodyPart();
        body.setText("Outer body", "UTF-8");
        mixed.addBodyPart(body);
        MimeBodyPart attached = new MimeBodyPart();
        attached.setDataHandler(new DataHandler(new ByteArrayDataSource(
                innerBytes.toByteArray(), "message/rfc822")));
        attached.setFileName("original.eml");
        attached.setDisposition(javax.mail.Part.ATTACHMENT);
        mixed.addBodyPart(attached);
        outer.setContent(mixed);
        outer.saveChanges();

        MailParser.ParsedContent parsed = MailParser.parseContent(outer);
        assertEquals("Outer body", parsed.plain.trim());
        assertEquals(1, parsed.attachments.size());
        assertEquals("original.eml", parsed.attachments.get(0).name);
        assertEquals("message/rfc822", parsed.attachments.get(0).mimeType);
        OutgoingMail.Attachment extracted = MailParser.extractAttachment(outer, 0);
        assertEquals("original.eml", extracted.name);
        String raw = new String(extracted.data, StandardCharsets.UTF_8);
        assertTrue(raw.contains("Forwarded original"));
    }

    @Test
    public void readsInputStreamBodyWithDeclaredCharset() throws Exception {
        Session session = Session.getInstance(new Properties());
        MimeMessage message = new MimeMessage(session);
        message.setContent("中文正文".getBytes("GBK"), "text/plain; charset=GBK");
        message.saveChanges();
        MailParser.ParsedContent parsed = MailParser.parseContent(message);
        assertEquals("中文正文", parsed.plain);
    }

    @Test
    public void errorClassificationMapsAuthNetworkAndUnknown() {
        assertEquals("auth", MailClient.classifyError(new javax.mail.AuthenticationFailedException("bad")));
        assertEquals("network", MailClient.classifyError(new java.net.UnknownHostException("no host")));
        assertEquals("network", MailClient.classifyError(new java.net.ConnectException("refused")));
        assertEquals("network", MailClient.classifyError(new javax.mail.MessagingException("connect failed")));
        assertEquals("auth", MailClient.classifyError(new javax.mail.MessagingException("Authentication failed")));
        assertEquals("unknown", MailClient.classifyError(new IllegalStateException("unexpected")));
    }
}
