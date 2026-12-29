package cn.songxu.download;

import java.util.*;

/** Byte ranges refer to the original compressed archive, including headers. */
final class ArchiveProgress {
    final String[] hashes;
    private final String title;
    private final int[] spans;
    private final List<Transfer.Component> rows;
    private final long[] verifiedBytes, received;
    private final boolean[] checked;
    private long done;
    private int complete;

    ArchiveProgress(String title, String[] labels, int[] spans, String[] hashes) {
        this.title=title;
        this.hashes=hashes;
        this.spans=spans;
        checked=new boolean[hashes.length];
        received=new long[hashes.length];
        verifiedBytes=new long[labels.length];
        long[] lengths=new long[labels.length];
        int start=0;
        for (int j=0;j<spans.length;j+=2) {
            lengths[spans[j+1]]+=spans[j]-start;
            start=spans[j];
        }
        List<Transfer.Component> parts=new ArrayList<>();
        for (int i=0;i<labels.length;i++) parts.add(new Transfer.Component(labels[i],lengths[i]));
        rows=Collections.unmodifiableList(parts);
    }

    synchronized Transfer.FileProgress snapshot() {
        return new Transfer.FileProgress(title+" · 已校验 "+complete+" / "+hashes.length+" 块",
                done,spans[spans.length-2],rows);
    }

    // A block can span several categories. Only credit its exact overlap with each.
    synchronized void update(int i,long bytes,boolean verified) {
        if (bytes==received[i] && checked[i]==verified) return;
        long offset=(long)i*ParallelFile.BLOCK;
        int start=0;
        for (int j=0;j<spans.length && start<offset+ParallelFile.BLOCK;j+=2) {
            int end=spans[j], k=spans[j+1];
            if (end>offset) {
                long left=Math.max(offset,start);
                long old=Math.max(0,Math.min(offset+received[i],end)-left);
                long now=Math.max(0,Math.min(offset+bytes,end)-left);
                Transfer.Component row=rows.get(k);
                row.bytes+=now-old;
                verifiedBytes[k]+=(verified ? now : 0)-(checked[i] ? old : 0);
                row.started=row.bytes>0;
                row.ready=verifiedBytes[k]==row.size;
            }
            start=end;
        }
        done+=bytes-received[i];
        received[i]=bytes;
        if (checked[i]!=verified) complete+=verified ? 1 : -1;
        checked[i]=verified;
    }
}
