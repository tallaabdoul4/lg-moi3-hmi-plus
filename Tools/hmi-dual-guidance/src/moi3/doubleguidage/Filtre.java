// Reconstructed from double-guidage.jar 1.0 (the original source file was not available).
// The code compiles to the same bytecode instructions; the comments are new.
package moi3.doubleguidage;

import com.lge.mib3oi.dsi.base.ServiceManager;
import de.vw.mib.asl.clientapi.ASLClientAPIRegistry;
import de.vw.mib.asl.clientapi.navigation.baseservice.NavigationBaseServiceAPI;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyAPI;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyFactory;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyInterceptor;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import org.dsi.ifc.carplay2.AppState;
import org.dsi.ifc.carplay2.AppStateRequest;
import org.dsi.ifc.carplay2.DSICarplay2;
import org.dsi.ifc.carplay2.DSICarplay2Listener;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceReference;

final class Filtre {
    // Values read from the compiled module. The original used org.dsi.ifc.carplay2.Constants.
    private static final int GUIDANCE = 2; // AppState.appStateID: route guidance
    private static final int PHONE = 2;    // AppState.owner: the iPhone
    private static final int NOBODY = 0;   // AppState.owner: nobody

    static File usb = new File("/tmp/USB");
    static final Filtre MODULE = new Filtre();
    private static int echecs; // errors so far; the module gives up after 20

    volatile boolean origine;   // a native route is active
    volatile boolean telephone; // the iPhone is guiding
    volatile boolean coupe;     // switched off by HMI+/double-guidage.off
    private boolean pret;
    private int secondes;
    private int essais;
    private DSIProxy proxy;
    // Last 8 pairs { filtered state, real state }.
    private final AppState[][][] memoire = new AppState[8][][];
    private int place;

    /** iPhone to car: hides "the iPhone is guiding" while a native route is active. */
    final DSIProxyInterceptor arrivee = new DSIProxyInterceptor() {
        public boolean before(String nom, int a, int b, Object[] args) {
            try {
                if (args != null && args.length >= 3 && args[1] instanceof AppState[] && args[2] instanceof Integer) {
                    AppState[] etats = (AppState[]) args[1];
                    boolean avant = telephone;
                    telephone = telephoneGuide(etats);
                    if (telephone != avant)
                        ligne("iPhone : " + (telephone ? "guide" : "ne guide plus") + " ; route d'origine : " + (origine ? "active" : "aucune"));
                    if (telephone && origine && !coupe) {
                        AppState[] filtre = sansGuidage(etats);
                        synchronized (memoire) {
                            memoire[place] = new AppState[][] {filtre, etats};
                            place = (place + 1) % memoire.length;
                        }
                        args[1] = filtre;
                        if (!avant) ligne("arrêt de la route d'origine évité");
                    }
                }
            } catch (Throwable e) {
                ligne("filtre arrivée : " + e);
            }
            return true;
        }

        public void after(String nom, int a, int b, Object[] args) {}
    };

    /** Car to iPhone: gives the real state back, and drops "Native navigation started" while the iPhone guides. */
    final DSIProxyInterceptor depart = new DSIProxyInterceptor() {
        public boolean before(String nom, int a, int b, Object[] args) {
            try {
                if (args != null && args.length == 2 && args[1] instanceof AppState[]) {
                    synchronized (memoire) {
                        for (AppState[][] paire : memoire)
                            if (paire != null && paire[0] == args[1]) args[1] = paire[1];
                    }
                } else if (args != null && args.length == 3 && args[1] instanceof AppStateRequest[] && !coupe && telephone && seulementRoute(args)) {
                    ligne("Waze conservé : l'iPhone n'est pas prévenu de la route d'origine");
                    return false; // the message is not sent
                }
            } catch (Throwable e) {
                ligne("filtre départ : " + e);
            }
            return true;
        }

        public void after(String nom, int a, int b, Object[] args) {}
    };

    private NavigationBaseServiceAPI navigation;
    private final StringBuilder journal = new StringBuilder();
    private boolean modifie;
    private String nom;

    public static void tick() {
        if (echecs > 20) return;
        try {
            MODULE.battement();
        } catch (Throwable e) {
            echecs++;
            MODULE.ligne("erreur : " + e);
        }
    }

    static boolean telephoneGuide(AppState[] etats) {
        if (etats != null)
            for (AppState etat : etats)
                if (etat != null && etat.appStateID == GUIDANCE && etat.owner == PHONE) return true;
        return false;
    }

    /** Copy of the states where nobody owns the route guidance. */
    private static AppState[] sansGuidage(AppState[] etats) {
        AppState[] copie = (AppState[]) etats.clone();
        for (int i = 0; i < copie.length; i++)
            if (copie[i] != null && copie[i].appStateID == GUIDANCE && copie[i].owner == PHONE)
                copie[i] = new AppState(copie[i].appStateID, NOBODY, copie[i].speechMode);
        return copie;
    }

    /** True if the request only announces a native route, so calls, music and Siri always go through. */
    private static boolean seulementRoute(Object[] args) {
        AppStateRequest[] demandes = (AppStateRequest[]) args[1];
        return "Native navigation started".equals(args[2])
            && (args[0] == null || ((Object[]) args[0]).length == 0)
            && demandes.length == 1 && demandes[0] != null
            && demandes[0].appStateID == GUIDANCE && demandes[0].state;
    }

    private void battement() throws Exception {
        secondes++;
        if (!pret && essais < 60 && secondes >= 3) {
            essais++;
            DSIProxyAPI api = DSIProxyFactory.getDSIProxyAPI();
            proxy = api == null ? null : api.getDSIProxy();
            if (proxy != null) {
                proxy.addServiceInterceptor(DSICarplay2.class, depart);
                proxy.addListenerInterceptor(DSICarplay2Listener.class, arrivee);
                pret = true;
                ligne("double-guidage 1.0 en place");
            }
        }
        if (navigation == null && secondes >= 3) {
            BundleContext contexte = ServiceManager.bundleContext;
            ServiceReference reference = contexte == null ? null : contexte.getServiceReference(ASLClientAPIRegistry.class.getName());
            ASLClientAPIRegistry registre = reference == null ? null : (ASLClientAPIRegistry) contexte.getService(reference);
            navigation = registre == null ? null : (NavigationBaseServiceAPI) registre.getAPI(NavigationBaseServiceAPI.class, 0);
        }
        if (navigation != null) {
            NavigationBaseServiceAPI.Attributes attributs = navigation.attributes();
            boolean active = attributs.isGuidanceActiveValid() && attributs.getGuidanceActive();
            if (active != origine) {
                origine = active;
                ligne("route d'origine : " + (active ? "active" : "arrêtée") + " ; iPhone : " + (telephone ? "guide" : "ne guide pas"));
            }
        }
        if (secondes % 5 == 0) cle();
    }

    private synchronized void ligne(String texte) {
        if (journal.length() < 200000)
            journal.append(new SimpleDateFormat("HH:mm:ss").format(new Date())).append("  ").append(texte).append("\r\n");
        modifie = true;
    }

    /** Finds the USB stick, reads the off switch and writes the log. */
    private void cle() {
        File[] ports = usb.listFiles();
        if (ports == null) return;
        for (File port : ports) {
            File[] volumes = port.listFiles();
            if (volumes != null)
                for (File volume : volumes) {
                    File hmi = new File(volume, "HMI+");
                    if (!new File(hmi, "modules/double-guidage.jar").isFile()) continue;
                    boolean off = new File(hmi, "double-guidage.off").isFile();
                    if (off != coupe) {
                        coupe = off;
                        ligne(off ? "filtre coupé par la clé" : "filtre remis");
                    }
                    ecrire(new File(hmi, "logs"));
                    return;
                }
        }
    }

    private void ecrire(File dossier) {
        byte[] octets;
        synchronized (this) {
            if (!modifie) return;
            octets = journal.toString().getBytes(StandardCharsets.UTF_8);
            modifie = false;
        }
        if (nom == null)
            nom = "double-guidage-" + new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()) + ".txt";
        try {
            if (!dossier.isDirectory() && !dossier.mkdirs()) throw new IOException("dossier logs");
            FileOutputStream sortie = new FileOutputStream(new File(dossier, nom));
            try {
                sortie.write(octets);
                sortie.getFD().sync();
            } finally {
                sortie.close();
            }
        } catch (IOException e) {
            synchronized (this) {
                modifie = true;
            }
        }
    }
}
