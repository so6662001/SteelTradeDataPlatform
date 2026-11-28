package com.sdp.ports.signature;

/**
 * 签署后的文件。
 *
 * @param fileName 文件名
 * @param content  文件内容
 */
public record SignedDocument(String fileName, byte[] content) {

    public SignedDocument {
        content = content == null ? new byte[0] : content.clone();
    }

    @Override
    public byte[] content() {
        return content.clone();
    }

    @Override
    public String toString() {
        return "SignedDocument[fileName=" + fileName + ", bytes=" + content.length + "]";
    }
}
