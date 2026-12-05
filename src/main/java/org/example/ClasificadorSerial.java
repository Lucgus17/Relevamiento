package org.example;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Detecta el tipo de equipo (CPU, Monitor, Teléfono IP, Cámara, Firma digital,
 * Lector Optico, IMPRESORA, ESCANER) a partir del número de serie.
 *
 * Cómo decide:
 *  1. Normaliza la serie (mayúsculas, sin espacios ni guiones).
 *  2. La compara con una tabla de reglas (largo + alfabeto + prefijo, o una
 *     expresión regular para las marcas cuyo serial tiene estructura).
 *     Prueba también la serie sin la "S" inicial que a veces agrega el lector
 *     de código de barras, y con las confusiones típicas de lectura
 *     (O/0, I/1, S/5, B/8), que puntúan menos.
 *  3. Se queda con el mejor puntaje de cada tipo:
 *       AUTO         = un tipo se impone con claridad  -> se asigna solo.
 *       DUDA         = hay varios candidatos o poca evidencia -> se le pregunta al usuario.
 *       DESCONOCIDO  = ninguna regla coincide -> se le pregunta con la lista completa.
 *
 * Para ampliar el detector, agregá líneas en el bloque estático de abajo
 * (pref / debil / patron) o regeneralo con más datos.
 */
public final class ClasificadorSerial {

    public enum Estado { AUTO, DUDA, DESCONOCIDO }

    /** marca: solo viene cargada cuando el estado es AUTO (sirve como pista visual). */
    public record Resultado(Estado estado, String tipo, String marca, List<String> candidatos, String serial) {}

    // Mismos textos que usa la aplicación
    public static final String CPU = "CPU";
    public static final String MONITOR = "Monitor";
    public static final String TELEFONO_IP = "Teléfono IP";
    public static final String CAMARA = "Cámara";
    public static final String FIRMA = "Firma digital";
    public static final String LECTOR = "Lector Optico";
    public static final String IMPRESORA = "IMPRESORA";
    public static final String ESCANER = "ESCANER";

    /** Orden de preferencia ante empates exactos (primero los más frecuentes). */
    private static final List<String> ORDEN =
            List.of(CPU, MONITOR, TELEFONO_IP, CAMARA, FIRMA, LECTOR, IMPRESORA, ESCANER);

    private static final int PUNTAJE_DEBIL = 10;          // solo largo + alfabeto: nunca alcanza para asignar solo
    private static final int PUNTAJE_MINIMO_AUTO = 16;    // por debajo se pregunta siempre
    private static final int MARGEN_AUTO = 6;             // ventaja mínima sobre el segundo tipo
    private static final int PENALIDAD_S_INICIAL = 2;
    private static final int PENALIDAD_CONFUSION = 8;
    private static final int MAX_CANDIDATOS = 4;

    private record Regla(String tipo, String marca, Set<Integer> largos, boolean soloDigitos,
                         List<String> prefijos, Pattern patron, int puntajePatron, int ajuste) {}

    private record Variante(String texto, int penalidad, boolean plegada) {}

    private static final List<Regla> REGLAS = new ArrayList<>();

    private ClasificadorSerial() {}

    // ───────────────────────── Helpers para cargar reglas ─────────────────────────

    /** "7,8,20" -> esos largos. "*" -> cualquier largo (conjunto vacío). */
    private static Set<Integer> largos(String csv) {
        Set<Integer> s = new HashSet<>();
        if (csv.trim().equals("*")) return s;
        for (String p : csv.split(",")) s.add(Integer.parseInt(p.trim()));
        return s;
    }

    /** Regla por prefijo: el serial debe tener alguno de esos largos y empezar con alguno de esos prefijos. */
    private static void pref(String tipo, String marca, String largos, boolean soloDigitos, String... prefijos) {
        REGLAS.add(new Regla(tipo, marca, largos(largos), soloDigitos, List.of(prefijos), null, 0, 0));
    }

    /** Prefijo exclusivo de un tipo: vale para cualquier largo (puntúa algo menos que el prefijo con largo conocido). */
    private static void prefAny(String tipo, String marca, boolean soloDigitos, String... prefijos) {
        REGLAS.add(new Regla(tipo, marca, largos("*"), soloDigitos, List.of(prefijos), null, 0, 4));
    }

    /** Regla débil: solo largo y alfabeto. Sirve para sugerir, nunca para asignar solo. */
    private static void debil(String tipo, String marca, String largos, boolean soloDigitos) {
        REGLAS.add(new Regla(tipo, marca, largos(largos), soloDigitos, List.of(), null, 0, 0));
    }

    /** Regla por estructura (expresión regular) con puntaje propio. */
    private static void patron(String tipo, String marca, String largos, String regex, int puntaje) {
        REGLAS.add(new Regla(tipo, marca, largos(largos), false, List.of(), Pattern.compile(regex), puntaje, 0));
    }

    static {
        patron(CAMARA, "LOGITECH", "12", "^(1[5-9]|2[0-9])(0[1-9]|[1-4][0-9]|5[0-3])[A-Z]{2}[A-Z0-9]{6}$", 28);
        patron(MONITOR, "COMPAQ / LG", "12", "^[0-9]{3}[A-Z]{2}[A-Z0-9]{7}$", 28);
        patron(CPU, "DELL", "7", "^[0-9BCDFGHJKLMNPQRSTVWXYZ]{7}$", 16);
        patron(MONITOR, "DELL", "18,19,20,21,22,23,24", "^[A-Z]{2}0[A-Z0-9]{15,21}$", 26);
        patron(ESCANER, "KODAK", "8", "^[4-6][0-9]{7}$", 24);
        pref(MONITOR, "IBM", "7", false, "23", "66");
        pref(CAMARA, "GENIUS", "12", false, "377", "378", "381", "UU2");
        pref(CAMARA, "GENIUS", "14", false, "31C", "33I", "36K");
        pref(CAMARA, "JETION", "9", true, "275");
        pref(CAMARA, "MOUNTING HOLE", "11", false, "FTT");
        pref(CAMARA, "NETMAK", "5", false, "NMW");
        pref(CAMARA, "POLYCOM", "8", true, "183", "184", "191", "192", "193");
        pref(CAMARA, "TANDBERG", "12", false, "A1A");
        pref(CPU, "ASUS", "15", false, "K8M", "N1M", "N4M");
        pref(CPU, "AXUS", "6", true, "360");
        pref(CPU, "AXUS", "12", false, "A30");
        pref(CPU, "BANGHO", "6", true, "348", "349", "615");
        pref(CPU, "BANGHO", "7", false, "C00", "C34", "CLO");
        pref(CPU, "BANGHO", "8", false, "CK0");
        pref(CPU, "BANGHO", "9", false, "TE0");
        pref(CPU, "BANGHO", "16", true, "080");
        pref(CPU, "CISCO SYSTEM", "14", false, "848");
        pref(CPU, "COMPAQ", "10", false, "630");
        pref(CPU, "COMPAQ", "12", false, "030", "603", "623", "630", "634", "635", "6X1", "7P3", "916", "930", "A24", "A30", "F03", "F04", "H24");
        pref(CPU, "COMPAQ", "18", false, "F03");
        pref(CPU, "CP PROLINEA NET", "11", false, "455", "635");
        pref(CPU, "CX", "7", false, "CX5");
        pref(CPU, "CX", "11", false, "CX9");
        pref(CPU, "CX", "12", true, "000");
        pref(CPU, "CX", "15", true, "169");
        pref(CPU, "CX", "18", false, "001");
        pref(CPU, "DTK COMPUTER", "10", false, "274");
        pref(CPU, "EPSON", "9", false, "78M");
        pref(CPU, "EPSON", "10", false, "023", "78M", "7F4");
        pref(CPU, "FLEXXUS", "6", false, "CPU");
        pref(CPU, "GIGABYTE", "10", true, "190");
        pref(CPU, "H P", "6", false, "D76");
        pref(CPU, "H P", "10", false, "8CG", "BR8", "BR9", "MDX", "MWD", "MX2", "MXD", "MXJ", "MXL", "MXQ", "USE");
        pref(CPU, "H P", "11", false, "MXL");
        pref(CPU, "IBM", "7", false, "33C", "66A", "709", "789", "78A", "78C", "78H", "78L", "78Y", "78Z", "799", "82A", "82B", "82C", "KCG", "KCH");
        pref(CPU, "IBM", "8", false, "23B");
        pref(CPU, "IBM", "10", false, "MX6");
        pref(CPU, "INTEL", "12", false, "G6A");
        pref(CPU, "LATINDATA", "6", true, "092");
        pref(CPU, "LENOVO", "7", false, "MJ6", "MJ7", "MJM", "PB0", "PB8", "PBE");
        pref(CPU, "LENOVO", "8", false, "MJ0", "SMJ", "YL0", "YLT");
        pref(CPU, "LENOVO", "9", false, "SMJ");
        pref(CPU, "LENOVO", "20", false, "1S1");
        pref(CPU, "NOGA NET", "11", true, "232");
        pref(CPU, "OMNIDATA", "10", true, "140");
        pref(CPU, "PENTACOM", "6", true, "303", "304", "305", "306", "307", "308", "325");
        pref(CPU, "PENTACOM", "10", false, "260");
        pref(CPU, "PENTACOM", "12", false, "F73");
        pref(CPU, "PENTIUM", "11", true, "121");
        pref(CPU, "PERFOMANCE", "5", true, "807");
        pref(CPU, "SAMSUNG", "9", true, "901", "903", "904");
        pref(CPU, "SAMSUNG", "10", false, "901");
        pref(CPU, "SAMSUNG", "12", false, "A30");
        pref(CPU, "SAMSUNG", "13", false, "9C5", "9CS");
        pref(CPU, "SIEMENS", "10", false, "YBG");
        pref(CPU, "SIN MARCA", "5", true, "575", "804", "844");
        pref(CPU, "SIN MARCA", "6", true, "051", "328");
        pref(CPU, "UNISYS", "9,10", true, "497");
        debil(CPU, "XPERTS", "4", true);
        pref(CPU, "XPERTS", "6", true, "180");
        pref(CPU, "ZENIT", "10", false, "S04");
        pref(ESCANER, "CANOPY", "9", false, "KDH", "KDT", "KEC");
        pref(ESCANER, "EPSON", "10", false, "KSJ", "Q5E", "RYU", "RZ9", "X2V");
        pref(ESCANER, "GADNIC", "6", false, "SCA");
        pref(ESCANER, "H P", "9", false, "SG8");
        pref(ESCANER, "H P", "10", false, "333", "341", "5G8", "CN0", "CN1", "CN3", "CN4", "CN5", "CN7", "CN8", "CN9", "CT0");
        pref(ESCANER, "H P", "12", false, "CN9");
        pref(ESCANER, "H P", "14", false, "CN3", "CN4", "CN5", "CN8");
        pref(ESCANER, "IRISCAN", "5", true, "026", "028", "029");
        pref(ESCANER, "IRISCAN 5 WIFI", "4", true, "182", "183");
        pref(ESCANER, "KODAK", "8", false, "443", "453", "465", "476", "515", "521", "525", "539", "540", "626", "S39");
        pref(ESCANER, "RICOH", "11", false, "Q28");
        pref(FIRMA, "ASUS", "12", true, "128");
        pref(FIRMA, "ATHENA", "9,13", false, "R30");
        pref(FIRMA, "ATHENA", "11", true, "280");
        pref(FIRMA, "ATHENA", "12", false, "11A", "128");
        pref(FIRMA, "FEITIAN", "9,13", false, "R30");
        pref(FIRMA, "SIN MARCA", "12", false, "11A", "128");
        pref(FIRMA, "SIN MARCA", "13", false, "R30");
        pref(IMPRESORA, "BROTHER", "9", false, "H5Z");
        pref(IMPRESORA, "BROTHER", "15,16", false, "U63");
        pref(IMPRESORA, "EPSON", "10", false, "B4W");
        pref(IMPRESORA, "H P", "10", false, "167", "BRA", "BRB", "BRC", "BRD", "BRF", "BRJ", "CNC", "CNF", "CNR", "JPB", "JPD", "TH5", "TH6", "USE", "USQ", "VNC", "VNF");
        pref(IMPRESORA, "KYOCERA", "14", false, "XQN");
        pref(IMPRESORA, "LEXMARK", "5", false, "M21", "M40", "M41");
        pref(IMPRESORA, "LEXMARK", "7", false, "72H", "72M", "72R", "790", "791", "792", "945", "946", "S79");
        pref(IMPRESORA, "LEXMARK", "8", false, "S72");
        pref(IMPRESORA, "LEXMARK", "12", false, "45M", "509");
        pref(IMPRESORA, "LEXMARK", "13", false, "350", "406", "451", "455", "502", "505", "701");
        pref(IMPRESORA, "LEXMARK", "14", false, "S40", "S45", "S46", "S50");
        pref(IMPRESORA, "SAMSUNG", "14", false, "077", "0AW");
        pref(IMPRESORA, "SAMSUNG", "15,16", false, "077");
        pref(IMPRESORA, "XEROX", "10", true, "335", "396", "399");
        pref(IMPRESORA, "XEROX", "11", false, "399", "S33", "S39");
        pref(LECTOR, "HOLEYWELL", "9", false, "521");
        pref(LECTOR, "HOLEYWELL", "10", false, "151", "152", "153", "162", "163", "2M1");
        pref(LECTOR, "METROLOGIC", "9", true, "520");
        pref(LECTOR, "METROLOGIC", "10", false, "210", "2M1", "350", "520");
        pref(LECTOR, "NISUTA", "13", false, "202");
        pref(LECTOR, "SIN MARCA", "10", false, "152", "153", "163");
        pref(LECTOR, "SYMBOL", "6", false, "SYH", "Y54", "Y5F", "Y5G", "Y5H", "YAD");
        pref(LECTOR, "SYMBOL", "7", false, "SV5", "SY4", "SY5", "SYH", "SYS");
        pref(MONITOR, "ACER", "14", false, "AN1");
        pref(MONITOR, "ACER", "20", false, "MML");
        pref(MONITOR, "ALTRON", "10", false, "HME");
        pref(MONITOR, "AOC", "10", false, "H8U");
        pref(MONITOR, "AOC", "13", false, "A5S");
        pref(MONITOR, "AXUS", "13", false, "C30");
        pref(MONITOR, "BANGHO", "7", false, "M00");
        pref(MONITOR, "BANGHO", "8", false, "MK0");
        pref(MONITOR, "BELTRON", "10", false, "H8U");
        pref(MONITOR, "BELTRON", "13", false, "K4P");
        pref(MONITOR, "BELTRON", "14", false, "AN1", "WE0");
        pref(MONITOR, "CENTURY COMPUTER", "14", false, "DT1");
        pref(MONITOR, "COMPAQ", "10", false, "CNC");
        debil(MONITOR, "COMPAQ", "12", false);
        pref(MONITOR, "CORADIR", "7", false, "MC0");
        pref(MONITOR, "CX", "18", false, "UGC");
        pref(MONITOR, "DATAS", "11", false, "M67");
        pref(MONITOR, "DATAS", "12", true, "930");
        pref(MONITOR, "DELL", "20", false, "CN0");
        pref(MONITOR, "DTK COMPUTER", "10", false, "274");
        pref(MONITOR, "EPSON", "8", false, "J52");
        pref(MONITOR, "EPSON", "10", true, "701", "914");
        pref(MONITOR, "H P", "9", true, "331");
        pref(MONITOR, "H P", "10", false, "1CR", "3CP", "3CQ", "6CM", "CNC", "CNK", "CNN", "KR9", "KRS", "MX3", "MX7", "MX9", "MXA");
        pref(MONITOR, "H P", "11", false, "MXD");
        pref(MONITOR, "H P", "12", false, "952");
        pref(MONITOR, "H P", "13", false, "AU0");
        pref(MONITOR, "HIKVISION", "11", true, "301");
        debil(MONITOR, "IBM", "7", false);
        pref(MONITOR, "LATINDATA", "6", true, "091", "092");
        pref(MONITOR, "LENOVO", "7", false, "V41");
        pref(MONITOR, "LENOVO", "8", false, "SV3", "SV4", "SVB");
        pref(MONITOR, "LENOVO", "20", false, "1S6");
        pref(MONITOR, "LG", "11", false, "511");
        pref(MONITOR, "LG", "12", false, "105", "306", "510", "511", "607", "906");
        pref(MONITOR, "OLIVETTI", "10", true, "645");
        pref(MONITOR, "PHILIPS", "14", false, "BZ0", "UHB", "UK0", "ZV0");
        pref(MONITOR, "SAMSUNG", "6", false, "541", "930", "ML4");
        pref(MONITOR, "SAMSUNG", "7", true, "120");
        pref(MONITOR, "SAMSUNG", "8", true, "003", "012", "110");
        pref(MONITOR, "SAMSUNG", "9", false, "100", "W10", "Z10");
        pref(MONITOR, "SAMSUNG", "10", false, "H2I", "H2J", "H8Y", "KR9");
        pref(MONITOR, "SAMSUNG", "13", false, "DP1");
        pref(MONITOR, "SAMSUNG", "14", false, "0PJ", "BZV", "DT1", "LB1", "TW2");
        pref(MONITOR, "SAMSUNG", "15", false, "0PJ", "211", "AR1", "AV1", "DT1", "HA1", "LB1", "LE1", "MJ1", "PE1", "S04", "SC1");
        pref(MONITOR, "SAMTRON", "10", true, "920", "921", "922");
        pref(MONITOR, "TRC", "7", true, "800");
        pref(MONITOR, "UNISYS", "8", true, "503");
        pref(MONITOR, "UNISYS", "9", false, "502", "503", "523", "553", "DBL");
        pref(MONITOR, "UNISYS", "10,11", true, "191");
        pref(MONITOR, "VIEW SONIC", "10", false, "EW9");
        pref(MONITOR, "VTC", "9", true, "381");
        pref(MONITOR, "VTC", "10", true, "058");
        pref(MONITOR, "ZENIT", "14", false, "MYZ");
        pref(TELEFONO_IP, "CALL MANAGER", "11", false, "FTX");
        pref(TELEFONO_IP, "CISCO SYSTEM", "10", false, "FC1", "FCH", "W2P", "WZP");
        pref(TELEFONO_IP, "CISCO SYSTEM", "11", false, "5IB", "7BB", "FCH", "FHG", "INM", "PTY", "PUC", "WSP", "WVT", "WZP");
        pref(TELEFONO_IP, "CISCO SYSTEM", "12", false, "A40", "SFC", "SWV", "SWZ");
        pref(TELEFONO_IP, "D-LINK", "13", false, "PPO", "PQ0");
        pref(TELEFONO_IP, "SIN MARCA", "11", false, "FCH");
        pref(CAMARA, "GENIUS", "12", false, "381040");
        pref(CAMARA, "LOGITECH", "12", false, "1806L");
        pref(CAMARA, "LOGITECH", "12", false, "1831");
        pref(CAMARA, "LOGITECH", "12", false, "2025");
        pref(CAMARA, "LOGITECH", "12", false, "2101");
        pref(CAMARA, "LOGITECH", "12", false, "2110", "2115");
        pref(CAMARA, "POLYCOM", "8", false, "1831");
        pref(CAMARA, "POLYCOM", "8", false, "1912");
        pref(CPU, "COMPAQ", "12", false, "9304");
        pref(CPU, "CP PROLINEA NET", "11", false, "4558");
        pref(CPU, "DELL", "7", false, "CN4G");
        pref(CPU, "DELL", "7", false, "CN56");
        pref(CPU, "DELL", "7", false, "CN77");
        pref(CPU, "DELL", "7", false, "CN888");
        pref(CPU, "H P", "10", false, "USE0", "USE3");
        pref(CPU, "IBM", "7", false, "66AY");
        pref(CPU, "IBM", "8", false, "23BL");
        pref(CPU, "LATINDATA", "6", false, "09225");
        pref(CPU, "PENTACOM", "6", false, "3050", "3051");
        pref(CPU, "PENTACOM", "6", false, "3060", "3061");
        pref(CPU, "XPERTS", "4", false, "1003");
        pref(CPU, "XPERTS", "4", false, "1106");
        pref(CPU, "XPERTS", "4", false, "1122");
        pref(CPU, "XPERTS", "4", false, "1327");
        pref(CPU, "XPERTS", "6", false, "18068");
        pref(CPU, "ZENIT", "10", false, "S044");
        pref(ESCANER, "H P", "10", false, "CN0A", "CN0C");
        pref(ESCANER, "H P", "10", false, "CN42", "CN43", "CN44");
        pref(ESCANER, "H P", "10", false, "CN58");
        pref(ESCANER, "H P", "10", false, "CN75", "CN7C");
        pref(ESCANER, "H P", "10", false, "CN819", "CN81J", "CN872", "CN874", "CN883", "CN8AR");
        pref(ESCANER, "H P", "14", false, "CN43");
        pref(ESCANER, "H P", "14", false, "CN58");
        pref(ESCANER, "H P", "14", false, "CN88N");
        pref(ESCANER, "IRISCAN 5 WIFI", "4", false, "1835");
        pref(ESCANER, "KODAK", "8", false, "5216", "5219");
        pref(ESCANER, "KODAK", "8", false, "S394");
        pref(IMPRESORA, "H P", "10", false, "CNCF");
        pref(IMPRESORA, "H P", "10", false, "USEW");
        pref(IMPRESORA, "LEXMARK", "13", false, "3500");
        pref(IMPRESORA, "LEXMARK", "13", false, "4554");
        pref(IMPRESORA, "LEXMARK", "13", false, "5027", "5029");
        pref(IMPRESORA, "LEXMARK", "13", false, "7018");
        pref(IMPRESORA, "XEROX", "11", false, "S399");
        pref(LECTOR, "HOLEYWELL", "9", false, "5217");
        pref(LECTOR, "METROLOGIC", "10", false, "2103");
        pref(LECTOR, "METROLOGIC", "10", false, "3501");
        pref(LECTOR, "NISUTA", "13", false, "2022");
        pref(MONITOR, "COMPAQ", "10", false, "CNC8");
        pref(MONITOR, "COMPAQ", "12", false, "112B");
        pref(MONITOR, "COMPAQ", "12", false, "132B");
        pref(MONITOR, "COMPAQ", "12", false, "3052");
        pref(MONITOR, "DATAS", "12", false, "9306");
        pref(MONITOR, "DELL", "20", false, "CN03", "CN04", "CN0F");
        pref(MONITOR, "EPSON", "10", false, "7012");
        pref(MONITOR, "H P", "10", false, "CNC0", "CNC8", "CNC9");
        pref(MONITOR, "IBM", "7", false, "23BQ");
        pref(MONITOR, "IBM", "7", false, "66AW");
        pref(MONITOR, "LATINDATA", "6", false, "09223");
        pref(MONITOR, "LG", "12", false, "306N");
        pref(MONITOR, "SAMSUNG", "15", false, "2111");
        pref(MONITOR, "SAMSUNG", "15", false, "S040");
        pref(MONITOR, "SAMSUNG", "6", false, "9300");
        pref(MONITOR, "SAMSUNG", "8", false, "1100");
        pref(MONITOR, "SAMSUNG", "9", false, "1000");
        pref(MONITOR, "UNISYS", "10", false, "1917");
        pref(MONITOR, "UNISYS", "11", false, "1917");
        pref(MONITOR, "UNISYS", "9", false, "5023");
        pref(MONITOR, "VTC", "9", false, "381042");
    }

    // ───────────────────────────────── Clasificación ─────────────────────────────────

    public static String normalizar(String s) {
        if (s == null) return "";
        return s.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    /** Unifica los caracteres que el lector o el tipeo suelen confundir. */
    private static String plegar(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            switch (c) {
                case 'O' -> sb.append('0');
                case 'I' -> sb.append('1');
                case 'S' -> sb.append('5');
                case 'B' -> sb.append('8');
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    private static boolean soloDigitos(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) return false;
        }
        return !s.isEmpty();
    }

    private static List<Variante> variantes(String n) {
        List<Variante> v = new ArrayList<>();
        v.add(new Variante(n, 0, false));
        String sinS = (n.startsWith("S") && n.length() > 4) ? n.substring(1) : null;
        if (sinS != null) v.add(new Variante(sinS, PENALIDAD_S_INICIAL, false));
        v.add(new Variante(plegar(n), PENALIDAD_CONFUSION, true));
        if (sinS != null) v.add(new Variante(plegar(sinS), PENALIDAD_CONFUSION + PENALIDAD_S_INICIAL, true));
        return v;
    }

    private static int puntaje(Regla r, Variante v) {
        String t = v.texto();
        if (r.largos().isEmpty()) {
            if (t.length() < 6) return 0;                       // regla "cualquier largo"
        } else if (!r.largos().contains(t.length())) {
            return 0;
        }
        if (r.soloDigitos() && !soloDigitos(t)) return 0;

        if (r.patron() != null) {
            return r.patron().matcher(t).matches() ? r.puntajePatron() - v.penalidad() : 0;
        }
        if (r.prefijos().isEmpty()) {
            return (v.penalidad() == 0) ? PUNTAJE_DEBIL : 0;
        }
        int mejor = 0;
        for (String p : r.prefijos()) {
            String pp = v.plegada() ? plegar(p) : p;
            if (t.startsWith(pp) && t.length() >= p.length()) {
                // cuantos más caracteres iniciales se repiten, más específica es la regla
                int largo = Math.min(p.length(), 6);
                int pts = 20 + 2 * Math.min(largo, 3) + 4 * Math.max(0, largo - 3);
                mejor = Math.max(mejor, pts - v.penalidad() - r.ajuste());
            }
        }
        return mejor;
    }

    public static Resultado clasificar(String serialCrudo) {
        String n = normalizar(serialCrudo);
        if (n.length() < 3) return new Resultado(Estado.DESCONOCIDO, null, null, List.of(), n);

        List<Variante> vars = variantes(n);
        Map<String, Integer> mejorPorTipo = new LinkedHashMap<>();
        Map<String, String> marcaPorTipo = new LinkedHashMap<>();

        for (Regla r : REGLAS) {
            int mejor = 0;
            for (Variante v : vars) mejor = Math.max(mejor, puntaje(r, v));
            if (mejor <= 0) continue;
            Integer actual = mejorPorTipo.get(r.tipo());
            if (actual == null || mejor > actual) {
                mejorPorTipo.put(r.tipo(), mejor);
                marcaPorTipo.put(r.tipo(), r.marca());
            }
        }

        if (mejorPorTipo.isEmpty()) return new Resultado(Estado.DESCONOCIDO, null, null, List.of(), n);

        List<Map.Entry<String, Integer>> ranking = new ArrayList<>(mejorPorTipo.entrySet());
        ranking.sort((a, b) -> {
            int c = Integer.compare(b.getValue(), a.getValue());
            return c != 0 ? c : Integer.compare(ORDEN.indexOf(a.getKey()), ORDEN.indexOf(b.getKey()));
        });

        int top = ranking.get(0).getValue();
        int segundo = ranking.size() > 1 ? ranking.get(1).getValue() : 0;
        String tipoTop = ranking.get(0).getKey();

        if (top >= PUNTAJE_MINIMO_AUTO && top - segundo >= MARGEN_AUTO) {
            return new Resultado(Estado.AUTO, tipoTop, marcaPorTipo.get(tipoTop), List.of(tipoTop), n);
        }

        List<String> candidatos = new ArrayList<>();
        for (Map.Entry<String, Integer> e : ranking) {
            if (candidatos.size() < MAX_CANDIDATOS) candidatos.add(e.getKey());
        }
        return new Resultado(Estado.DUDA, null, null, candidatos, n);
    }
}