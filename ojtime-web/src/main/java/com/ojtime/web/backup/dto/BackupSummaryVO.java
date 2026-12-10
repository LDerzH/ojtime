package com.ojtime.web.backup.dto;

/**
 * 文件备份汇总信息：总快照数、总占用磁盘空间等。
 */
public class BackupSummaryVO {

    /** 快照总数 */
    private int count;

    /** 总实际占用字节数（du -shc 合计，硬链接共享不计） */
    private long totalBytes;

    /** 总占用可读文本 */
    private String totalSizeText;

    /** 精简快照数 */
    private int liteCount;

    /** 完整快照数 */
    private int fullCount;

    public int getCount() { return count; }
    public void setCount(int count) { this.count = count; }

    public long getTotalBytes() { return totalBytes; }
    public void setTotalBytes(long totalBytes) { this.totalBytes = totalBytes; }

    public String getTotalSizeText() { return totalSizeText; }
    public void setTotalSizeText(String totalSizeText) { this.totalSizeText = totalSizeText; }

    public int getLiteCount() { return liteCount; }
    public void setLiteCount(int liteCount) { this.liteCount = liteCount; }

    public int getFullCount() { return fullCount; }
    public void setFullCount(int fullCount) { this.fullCount = fullCount; }
}
