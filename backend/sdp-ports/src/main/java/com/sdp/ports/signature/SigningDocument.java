package com.sdp.ports.signature;

import com.sdp.ports.support.Digests;
import com.sdp.ports.support.PortArgs;

/**
 * 要签的文件。两份文件是否相同按文件名和内容摘要比较。
 *
 * @param fileName 文件名
 * @param content  文件内容
 */
public record SigningDocument(String fileName, byte[] content) {

    public SigningDocument {
        fileName = PortArgs.requireText(fileName, "document.fileName");
        if (content == null || content.length == 0) {
            throw PortArgs.missing("document.content");
        }
        content = content.clone();
    }

    @Override
    public byte[] content() {
        return content.clone();
    }

    /** 内容的 SHA-256 摘要，十六进制。 */
    public String digest() {
        return Digests.sha256Hex(content);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof SigningDocument that
                && fileName.equals(that.fileName) && digest().equals(that.digest());
    }

    @Override
    public int hashCode() {
        return fileName.hashCode() * 31 + digest().hashCode();
    }

    @Override
    public String toString() {
        return "SigningDocument[fileName=" + fileName + ", bytes=" + content.length + "]";
    }
}
