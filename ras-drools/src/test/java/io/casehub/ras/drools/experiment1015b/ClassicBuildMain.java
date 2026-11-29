package io.casehub.ras.drools.experiment1015b;

/**
 * THROWAWAY (issue 1015 round 2) problem 4: run with a classpath that also has drools-engine-classic
 * (drools-mvel) to build the same DRL variants WITHOUT the executable model.
 * args[0] = "classic" | "exec" | "both"
 */
public final class ClassicBuildMain {
    public static void main(String[] args) {
        String mode = args.length > 0 ? args[0] : "both";
        TimeDrls.variants().forEach((name, body) -> {
            String line = name + " ::";
            if (!mode.equals("exec")) line += " classic=" + Probe.tryBuildMsg(Probe.drl(body), false);
            if (!mode.equals("classic")) line += " exec=" + Probe.tryBuildMsg(Probe.drl(body), true);
            System.out.println("EXP1015B-MAIN | " + line);
        });
        if (!mode.equals("exec")) System.out.println("EXP1015B-MAIN | reproducer :: classic=" + Probe.tryBuildMsg(TimeDrls.REPRODUCER, false));
        if (!mode.equals("classic")) System.out.println("EXP1015B-MAIN | reproducer :: exec=" + Probe.tryBuildMsg(TimeDrls.REPRODUCER, true));
        System.exit(0);
    }
}
