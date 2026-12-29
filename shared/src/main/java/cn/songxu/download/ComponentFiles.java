package cn.songxu.download;

import java.io.File;
import java.util.*;
import java.util.concurrent.*;

/** Each row comes from the signed app. Only content hashes become URL/path segments. */
public final class ComponentFiles {
    private static final String ROOT="https://dl.ggaag.com/verity/parts/v1/";
    private ComponentFiles() {}

    public static List<File> fetch(File directory, String title, List<String> rows) throws Exception {
        Transfer job=Transfer.current();
        List<File> files=new ArrayList<>();
        List<Transfer.Component> parts=new ArrayList<>();
        List<Callable<Void>> work=new ArrayList<>();
        for (String row:rows) {
            String[] fields=row.split(" ",4);
            String hash=fields[2];
            if (!hash.matches("[0-9a-f]{64}")) throw new IllegalArgumentException();
            Transfer.Component part=new Transfer.Component(fields[0],Long.parseLong(fields[1]));
            File file=new File(directory,hash+".bin");
            files.add(file);
            parts.add(part);
            ParallelFile download=new ParallelFile(file,ROOT+file.getName(),part.size,hash,ignored -> {})
                    .withinGroup(n -> job.report(part,n));
            work.add(() -> {
                job.check();
                part.started=true;
                download.download(false);
                job.report(part,part.size);
                part.ready=true;
                return null;
            });
        }
        if (work.isEmpty()) return files;
        job.startComponents(title,parts);
        // Keep the install order independent of the network completion order.
        ExecutorService pool=Executors.newFixedThreadPool(Math.min(3,work.size()));
        CompletionService<Void> queue=new ExecutorCompletionService<>(pool);
        try {
            for (Callable<Void> action:work) queue.submit(action);
            for (int i=0;i<work.size();i++) queue.take().get();
            if (job.stopped) throw new Transfer.Stopped();
            return files;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Exception cause) throw cause;
            throw e;
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(45,TimeUnit.SECONDS);
        }
    }
}
