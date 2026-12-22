package openmsme.payroll.app;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Clock;

import openmsme.payroll.domain.Rates;

/**
 * PH Semi-Monthly Payroll: semi-monthly Philippine payroll with the SSS,
 * PhilHealth and Pag-IBIG contributions and the BIR withholding tax read from
 * an editable rate file, payslips, the payroll register, and the monthly
 * remittance schedule. Serves a small web interface on the loopback address and
 * keeps everything in one JSON file. Makes no outbound network connection.
 *
 * <pre>java -jar ph-semi-monthly-payroll.jar [-addr 127.0.0.1:8080]
 *     [-data ./ph-semi-monthly-payroll-data.json] [-rates ./payroll-rates.json]</pre>
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        String addr = "127.0.0.1:8080";
        String data = "./ph-semi-monthly-payroll-data.json";
        String ratesFile = "./payroll-rates.json";
        for (int i = 0; i < args.length; i++) {
            String a = args[i].replaceFirst("^--", "-");
            if ((a.equals("-addr") || a.equals("-data") || a.equals("-rates")) && i + 1 < args.length) {
                switch (a) {
                    case "-addr" -> addr = args[++i];
                    case "-data" -> data = args[++i];
                    default -> ratesFile = args[++i];
                }
            } else if (a.equals("-h") || a.equals("-help")) {
                System.out.println("usage: java -jar ph-semi-monthly-payroll.jar [-addr host:port]"
                        + " [-data file.json] [-rates payroll-rates.json]");
                return;
            } else {
                System.err.println("unknown argument " + args[i] + " (try -help)");
                System.exit(2);
            }
        }
        try {
            int colon = addr.lastIndexOf(':');
            if (colon < 0) {
                throw new IllegalArgumentException("-addr must be host:port, e.g. 127.0.0.1:8080");
            }
            InetSocketAddress socket = new InetSocketAddress(addr.substring(0, colon),
                    Integer.parseInt(addr.substring(colon + 1)));
            Path ratesPath = Path.of(ratesFile).toAbsolutePath().normalize();
            boolean fresh = !java.nio.file.Files.exists(ratesPath);
            Rates rates = RateFile.load(ratesPath);
            Store store = Store.open(Path.of(data));
            Server server = new Server(store, rates, ratesPath.toString(), Clock.systemDefaultZone(), socket);
            server.start();
            InetSocketAddress bound = server.address();
            System.out.println("PH Semi-Monthly Payroll");
            System.out.println("  open      http://" + bound.getHostString() + ":" + bound.getPort() + "/");
            System.out.println("  data file " + store.path());
            System.out.println("  rate file " + ratesPath + (fresh ? "  (just created from the starter)" : ""));
            if (!rates.verified()) {
                System.out.println();
                System.out.println("  ⚠ the rate tables are NOT verified: " + String.join(", ", rates.unverified()));
                System.out.println("    " + openmsme.payroll.domain.Reports.VERIFY);
                System.out.println("    Edit the rate file, then set each section's \"verified\" to true.");
                System.out.println("    Until then every payslip is stamped DRAFT and no payroll can be posted.");
                System.out.println();
            }
            if (RateFile.hasDerivedTable(rates)) {
                System.out.println("  tax table the withholding table in the rate file is not the one the BIR prints;"
                        + " open the page to replace it");
            }
            System.out.println("  offline   nothing is sent anywhere; stop with Ctrl-C");
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("ph-semi-monthly-payroll: " + e.getMessage());
            System.exit(1);
        }
    }
}
