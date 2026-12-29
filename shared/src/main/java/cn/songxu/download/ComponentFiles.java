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
        Map<String,Long> totals=new LinkedHashMap<>();
        Map<String,Transfer.Component> groups=new LinkedHashMap<>();
        for (String row:rows) {
            String[] fields=row.split(" ",4);
            totals.merge(fields[0],Long.parseLong(fields[1]),Long::sum);
        }
        totals.forEach((label,total) -> groups.put(label,new Transfer.Component(label,total)));
        List<Transfer.Component> parts=new ArrayList<>(groups.values());
        List<Callable<Void>> work=new ArrayList<>();
        Set<String> unique=new HashSet<>();
        Map<String,List<java.util.function.LongConsumer>> observers=new HashMap<>();
        for (String row:rows) {
            String[] fields=row.split(" ",4);
            String hash=fields[2];
            if (!hash.matches("[0-9a-f]{64}")) throw new IllegalArgumentException();
            Transfer.Component part=groups.get(fields[0]);
            long size=Long.parseLong(fields[1]);
            File file=new File(directory,hash+".bin");
            files.add(file);
            long[] last={0};
            List<java.util.function.LongConsumer> callbacks=observers.computeIfAbsent(hash,k->new ArrayList<>());
            callbacks.add(value -> {
                long n=value<0 ? size : value;
                synchronized (part) {
                    part.started=true;
                    job.report(part,part.bytes+n-last[0]);
                    last[0]=n;
                    if (value<0) {
                        part.verified+=size;
                        part.ready=part.verified==part.size;
                    }
                }
            });
            if (!unique.add(hash)) continue;
            ParallelFile download=new ParallelFile(file,ROOT+file.getName(),size,hash,ignored -> {})
                    .withinGroup(n -> callbacks.forEach(cb -> cb.accept(n)));
            work.add(() -> {
                job.check();
                callbacks.forEach(cb -> cb.accept(0));
                download.download(false);
                callbacks.forEach(cb -> cb.accept(-1L));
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
