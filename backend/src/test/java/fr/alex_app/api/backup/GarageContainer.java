package fr.alex_app.api.backup;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

/**
 * A single-node Garage (S3-compatible) with a bucket and two fixed keys: the API's and the erasing task's. MinIO no
 * longer publishes images; Garage stands for any S3-compatible host. Its image holds the binary only (no shell), so
 * the layout, keys and bucket are set by exec.
 */
final class GarageContainer extends GenericContainer<GarageContainer> {

    static final String BUCKET = "eactes-backup-test";
    static final String API_KEY = "GK0000000000000000000000a1";
    static final String API_SECRET = "a1".repeat(32);
    static final String GC_KEY = "GK0000000000000000000000c1";
    static final String GC_SECRET = "c1".repeat(32);

    GarageContainer() {
        super("dxflrs/garage:v2.1.0");
        withCopyFileToContainer(MountableFile.forClasspathResource("garage/garage.toml"), "/etc/garage.toml");
        withExposedPorts(3900);
        waitingFor(Wait.forListeningPort());
    }

    @Override
    public void start() {
        super.start();
        try {
            String node = null;
            for (int i = 0; i < 50 && node == null; i++) {
                for (String line : statusOrEmpty().split("\n")) {
                    if (line.contains("NO ROLE ASSIGNED")) {
                        node = line.trim().split("\\s+")[0];
                    }
                }
                if (node == null) {
                    Thread.sleep(200);
                }
            }
            garage("layout", "assign", "-z", "dc1", "-c", "1G", node);
            garage("layout", "apply", "--version", "1");
            garage("key", "import", "--yes", "-n", "api", API_KEY, API_SECRET);
            garage("key", "import", "--yes", "-n", "gc", GC_KEY, GC_SECRET);
            garage("bucket", "create", BUCKET);
            garage("bucket", "allow", "--read", "--write", BUCKET, "--key", API_KEY);
            garage("bucket", "allow", "--read", "--write", BUCKET, "--key", GC_KEY);
        } catch (Exception e) {
            throw new IllegalStateException("Garage setup failed", e);
        }
    }

    /** `garage status`, or "" while the node is still starting (its key not generated yet). */
    private String statusOrEmpty() {
        try {
            return garage("status");
        } catch (Exception e) {
            return "";
        }
    }

    private String garage(String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "/garage";
        System.arraycopy(args, 0, cmd, 1, args.length);
        ExecResult r = execInContainer(cmd);
        if (r.getExitCode() != 0) {
            throw new IllegalStateException(String.join(" ", args) + ": " + r.getStderr());
        }
        return r.getStdout();
    }

    String endpoint() {
        return "http://" + getHost() + ":" + getMappedPort(3900);
    }
}
