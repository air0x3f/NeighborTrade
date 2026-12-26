import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/** Run only in the isolated V19 backend network namespace. Optional profile uses synthetic sessions supplied on stdin only. */
public class MarketProbe {
    private static final HttpClient CLIENT = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(3)).build();

    record Endpoint(String name, String path, String token) {}

    static long sample(Endpoint query, CyclicBarrier gate) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:8080/api/" + query.path()))
            .timeout(Duration.ofSeconds(8));
        if (!query.token().isBlank()) request.header("Authorization", "Bearer " + query.token());
        var message = request.GET().build();
        gate.await(10, TimeUnit.SECONDS);
        long start = System.nanoTime();
        try {
            var result = CLIENT.send(message, HttpResponse.BodyHandlers.ofString());
            if (result.statusCode() != 200 || result.body().isBlank()
                    || (query.token().isBlank() && !result.body().contains("\"totalElements\""))) return -1;
            return System.nanoTime() - start;
        } catch (java.io.IOException failure) {
            return -1;
        }
    }

    static double percentile(long[] data, double fraction) {
        return data[(int)Math.ceil(data.length * fraction)-1] / 1e6;
    }

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.ROOT);
        System.out.println("route,clients,round,n,p50_ms,p95_ms,p99_ms,rps,errors");
        if (args.length == 0) {
            measure(new Endpoint("market", "products?size=12", ""));
            measure(new Endpoint("filter", "products?size=12&intentType=GIFT&minPrice=0&sort=price_asc", ""));
            return;
        }
        if (!Arrays.equals(args, new String[]{"--demo"})) throw new IllegalArgumentException();
        try (var input = new Scanner(System.in)) {
            while (input.hasNextLine()) {
                String[] fields = input.nextLine().split("\t", -1);
                if (fields.length != 3 || !fields[0].matches("[a-z-]{1,24}") ||
                        !fields[1].matches("[a-zA-Z0-9/?=&_-]+") || fields[2].isBlank())
                    throw new IllegalArgumentException("Invalid demo endpoint");
                measure(new Endpoint(fields[0],fields[1],fields[2]));
            }
        }
    }

    static void measure(Endpoint query) throws Exception {
        for (int i=0;i<12;i++) if (sample(query,new CyclicBarrier(1))<0) throw new IllegalStateException("warmup");
        for (int clients : new int[]{1,10,30,50}) {
            var pool = Executors.newFixedThreadPool(clients);
            try {
                for (int round=1;round<=3;round++) {
                    long start = System.nanoTime();
                    long[] times = new long[clients*2];
                    for (int batch=0;batch<2;batch++) {
                        var gate = new CyclicBarrier(clients);
                        var responses = pool.invokeAll(Collections.nCopies(clients, () -> sample(query,gate)),
                            20,TimeUnit.SECONDS);
                        for (int i=0;i<clients;i++) times[batch*clients+i] = (long)responses.get(i).get();
                    }
                    double elapsed = (System.nanoTime()-start)/1e9;
                    Arrays.sort(times);
                    long errors = Arrays.stream(times).filter(v -> v<0).count();
                    System.out.printf("%s,%d,%d,%d,%.2f,%.2f,%.2f,%.2f,%d%n",
                        query.name(),clients,round,times.length,
                        percentile(times,.5),percentile(times,.95),percentile(times,.99),times.length/elapsed,errors);
                    if (errors>0) throw new IllegalStateException("sample failed");
                }
            } finally { pool.shutdownNow(); }
        }
    }
}
