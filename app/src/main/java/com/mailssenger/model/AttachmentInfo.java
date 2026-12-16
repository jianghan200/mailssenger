package com.mailssenger.model;

/**
 * Attachment metadata. The actual bytes are fetched lazily and cached at
 * {@link #localPath}; the index is the attachment's position in MIME traversal
 * order and is used to ask the mail server for it later.
 */
public class AttachmentInfo {
    public String name = "";
    public String mimeType = "";
    public long size = -1;
    public String localPath = "";
    public int index = 0;
}
