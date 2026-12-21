package com.bruno.smash;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Escolha do nickname (v1.4): lógica pura, sem Android, testável headless.
 *
 * - Na primeira abertura (instalação nova ou primeira vez nesta versão) o jogo
 *   pede o nickname; a flag persistente só é marcada após confirmar, então nas
 *   próximas aberturas não pede de novo (editar continua possível no menu).
 * - A sugestão automática vem do nome do dispositivo/Bluetooth, que muitas
 *   vezes é algo como "Galaxy de Bruno" ou "Bruno's Galaxy": aqui extraímos
 *   o nome da pessoa quando dá; se for só modelo ("SM-S918B", "Galaxy S23"),
 *   não há sugestão e o campo vem vazio/com o nome atual.
 */
public final class Nickname {
    private Nickname() {}

    /** Deve pedir o nickname nesta abertura? Só enquanto nunca confirmou. */
    public static boolean devePedir(boolean jaEscolheu) {
        return !jaEscolheu;
    }

    /** Valor inicial do campo: nome já salvo de versão anterior tem prioridade;
     *  senão a sugestão do aparelho; senão vazio. */
    public static String valorInicial(String nomeSalvo, String sugestao) {
        if (nomeSalvo != null && !nomeSalvo.trim().isEmpty())
            return limparNome(nomeSalvo);
        if (sugestao != null && !sugestao.trim().isEmpty())
            return limparNome(sugestao);
        return "";
    }

    /**
     * Resolve o nome confirmado: o que foi digitado, limpo; se apagou tudo,
     * usa o fallback (sugestão/nome atual); se não há fallback, retorna null
     * (não confirma vazio — o diálogo continua aberto).
     */
    public static String resolverConfirmacao(String digitado, String fallback) {
        if (digitado != null && !digitado.trim().isEmpty())
            return limparNome(digitado);
        if (fallback != null && !fallback.trim().isEmpty())
            return limparNome(fallback);
        return null;
    }

    /** Limpa caracteres do protocolo e limita a 14 sem partir palavra:
     *  limita antes de sanitizar, senão o corte do sanitize parte a palavra. */
    private static String limparNome(String nome) {
        return limitar(Game.sanitize(limitar(nome.trim())));
    }

    /** Corta em 14 caracteres sem partir palavra ao meio, quando possível,
     *  e sem deixar conector pendurado no fim ("Maria de Lourdes" -> "Maria"). */
    static String limitar(String nome) {
        if (nome == null) return null;
        nome = nome.trim();
        if (nome.length() > 14) {
            String corte = nome.substring(0, 14);
            int espaco = corte.lastIndexOf(' ');
            if (espaco >= 3) corte = corte.substring(0, espaco);
            nome = corte.trim();
        }
        String[] palavras = nome.split("\\s+");
        int fim = palavras.length;
        while (fim > 1 && ehConector(palavras[fim - 1].toLowerCase(Locale.ROOT))) fim--;
        if (fim == palavras.length) return nome;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < fim; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(palavras[i]);
        }
        return sb.toString();
    }

    // Palavras de marca/modelo/genéricas: nunca são nome de pessoa.
    private static final Set<String> NAO_E_NOME = new HashSet<>();
    static {
        String[] palavras = {
            "galaxy", "iphone", "ipad", "pixel", "moto", "motorola", "redmi",
            "xiaomi", "samsung", "android", "celular", "telefone", "phone",
            "smartphone", "device", "aparelho", "meu", "minha", "novo", "nova",
            "pro", "ultra", "plus", "max", "note", "oneplus", "realme", "oppo",
            "vivo", "huawei", "honor", "lg", "sony", "xperia", "asus", "zenfone",
            "nokia", "infinix", "tecno", "positivo", "multilaser", "tablet",
            "watch", "buds", "airpods", "sm", "gt", "fe", "se", "mini", "lite",
            "prime", "play", "power", "edge", "neo", "flip", "fold", "a", "s",
            "de", "do", "da", "dos", "das", "the", "of"
        };
        for (String p : palavras) NAO_E_NOME.add(p);
    }

    private static boolean ehConector(String palavraLower) {
        return palavraLower.equals("de") || palavraLower.equals("do")
            || palavraLower.equals("da") || palavraLower.equals("dos")
            || palavraLower.equals("das");
    }

    /**
     * Um candidato parece nome de pessoa? Só letras (com acentos), 1–3 palavras
     * (conectores "de/do/da" no meio valem), sem dígitos, sem marca/modelo e
     * com pelo menos uma vogal (rejeita siglas tipo "SM").
     */
    static boolean pareceNomeDePessoa(String candidato) {
        if (candidato == null) return false;
        String c = candidato.trim();
        if (c.length() < 2) return false;
        String[] palavras = c.split("\\s+");
        if (palavras.length > 4) return false;
        boolean temVogal = false;
        int palavrasDeNome = 0;
        for (int i = 0; i < palavras.length; i++) {
            String p = palavras[i];
            String lower = p.toLowerCase(Locale.ROOT);
            if (ehConector(lower)) {
                if (i == 0 || i == palavras.length - 1) return false;
                continue;
            }
            if (NAO_E_NOME.contains(lower)) return false;
            // fragmento de possessivo inglês ("Bruno's") não é nome sozinho
            if (lower.endsWith("'s") || lower.endsWith("’s")) return false;
            for (int j = 0; j < p.length(); j++) {
                char ch = p.charAt(j);
                if (Character.isDigit(ch)) return false;
                if (!Character.isLetter(ch) && ch != '-' && ch != '\'') return false;
                if ("aeiouáéíóúâêôãõàèìòùäëïöü".indexOf(Character.toLowerCase(ch)) >= 0)
                    temVogal = true;
            }
            if (p.length() < 2) return false;
            palavrasDeNome++;
        }
        return temVogal && palavrasDeNome >= 1 && palavrasDeNome <= 3;
    }

    /** Remove palavras de marca/genéricas das pontas ("Bruno Galaxy" -> "Bruno",
     *  "Galaxy Bruno" -> "Bruno", "Meu Galaxy" -> ""). */
    private static String tirarMarcasDasPontas(String texto) {
        String[] palavras = texto.trim().split("\\s+");
        int ini = 0, fim = palavras.length;
        while (ini < fim && NAO_E_NOME.contains(palavras[ini].toLowerCase(Locale.ROOT))) ini++;
        while (fim > ini && NAO_E_NOME.contains(palavras[fim - 1].toLowerCase(Locale.ROOT))) fim--;
        StringBuilder sb = new StringBuilder();
        for (int i = ini; i < fim; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(palavras[i]);
        }
        return sb.toString();
    }

    private static String aceitar(String candidato) {
        if (candidato == null) return null;
        String c = candidato.replaceAll("[|;,\\n\\r]", " ").trim()
            .replaceAll("\\s+", " ");
        c = tirarMarcasDasPontas(c);
        if (!pareceNomeDePessoa(c)) return null;
        return limitar(c);
    }

    /**
     * Extrai o nome do dono de um nome de dispositivo/Bluetooth.
     * Ex.: "Galaxy de Bruno" -> "Bruno"; "Bruno's Galaxy" -> "Bruno";
     * "Celular da Maria Clara" -> "Maria Clara"; "Bruno" -> "Bruno";
     * "SM-S918B" / "Galaxy S23" / "iPhone" -> null (só modelo, sem sugestão).
     */
    public static String extrairNomeDoDono(String nomeDispositivo) {
        if (nomeDispositivo == null) return null;
        String s = nomeDispositivo.replace('_', ' ')
            .replaceAll("[|;,\\n\\r]", " ").trim().replaceAll("\\s+", " ");
        if (s.isEmpty()) return null;

        // 1) O texto inteiro já é um nome de pessoa ("Bruno", "Maria de Lourdes").
        String inteiro = aceitar(s);
        if (inteiro != null) return inteiro;

        // 2) Possessivo inglês: "Bruno's Galaxy", "Bruno’s iPhone".
        java.util.regex.Matcher m = java.util.regex.Pattern
            .compile("^(.+?)['’]s\\b.*$", java.util.regex.Pattern.CASE_INSENSITIVE)
            .matcher(s);
        if (m.matches()) {
            String dono = aceitar(m.group(1));
            if (dono != null) return dono;
        }

        // 3) "... de/do/da <Nome>" no fim: "Galaxy de Bruno", "Celular do Bruno".
        String lower = s.toLowerCase(Locale.ROOT);
        String[] conectores = {" de ", " do ", " da ", " dos ", " das "};
        int melhorPos = -1, melhorTam = 0;
        for (String con : conectores) {
            int pos = lower.lastIndexOf(con);
            if (pos > melhorPos) { melhorPos = pos; melhorTam = con.length(); }
        }
        if (melhorPos >= 0) {
            String dono = aceitar(s.substring(melhorPos + melhorTam));
            if (dono != null) return dono;
        }
        // Começando com conector: "de Bruno".
        for (String con : new String[]{"de ", "do ", "da ", "dos ", "das "}) {
            if (lower.startsWith(con)) {
                String dono = aceitar(s.substring(con.length()));
                if (dono != null) return dono;
            }
        }

        // 4) Entre parênteses: "Galaxy (Bruno)".
        m = java.util.regex.Pattern.compile("\\(([^)]+)\\)").matcher(s);
        while (m.find()) {
            String dono = aceitar(m.group(1));
            if (dono != null) return dono;
        }

        // 5) Separado por traço: "Bruno - Galaxy S23" ou "Galaxy - Bruno".
        if (s.contains(" - ")) {
            for (String parte : s.split(" - ")) {
                String dono = aceitar(parte);
                if (dono != null) return dono;
            }
        }
        return null;
    }

    /** Melhor sugestão entre as fontes, na ordem dada (dispositivo, Bluetooth...). */
    public static String melhorSugestao(String... fontes) {
        if (fontes == null) return null;
        for (String fonte : fontes) {
            String nome = extrairNomeDoDono(fonte);
            if (nome != null) return nome;
        }
        return null;
    }
}
