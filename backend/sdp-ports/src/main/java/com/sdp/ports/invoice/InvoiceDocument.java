package com.sdp.ports.invoice;

/**
 * 一份发票文件。
 *
 * @param fileName    文件名
 * @param contentType 内容类型
 * @param content     文件内容
 */
public record InvoiceDocument(String fileName, String contentType, byte[] content) {

    public InvoiceDocument {
        content = content == null ? new byte[0] : content.clone();
    }

    @Override
    public byte[] content() {
        return content.clone();
    }

    @Override
    public String toString() {
        return "InvoiceDocument[fileName=" + fileName + ", bytes=" + content.length + "]";
    }
}
