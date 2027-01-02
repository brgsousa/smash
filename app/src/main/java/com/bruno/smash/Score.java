package com.bruno.smash;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tabela de pontuação do multiplayer (v1.3).
 *
 * Cada celular tem um ID único de instalação (UUID gerado na primeira
 * abertura e guardado internamente; nunca aparece na tela). A tabela guarda,
 * por ID: nickname mais recente, total de partidas vencidas (campeão do
 * melhor de 3 ou 5 em multiplayer com pessoas) e carimbo de atualização.
 *
 * Sincronização: ao se encontrarem no lobby/partida, os celulares trocam as
 * tabelas e fazem merge — para cada ID vale o MAIOR número de vitórias
 * conhecido (o contador só cresce) e o nickname do carimbo mais recente.
 * Assim os pontos propagam de celular em celular e todos convergem para a
 * mesma tabela unificada.
 *
 * Lógica pura (sem Android), para poder testar headless. Todo acesso no app
 * acontece sob a trava única de estado (stateLock) da MainActivity.
 */
public class Score {
    /** Máximo de entradas enviadas numa sincronização (as maiores pontuações). */
    public static final int MAX_SYNC_ENTRIES = 50;
    /** Teto de entradas guardadas localmente (protege o armazenamento). */
    public static final int MAX_STORED_ENTRIES = 200;
    /** Quantos IDs de partidas contabilizadas lembrar (anti-duplicação). */
    public static final int MAX_COUNTED_MATCHES = 300;

    public static class Entry {
        public String id;
        public String nick;
        public int wins;
        public long updated; // millis

        public Entry(String id, String nick, int wins, long updated) {
            this.id = id; this.nick = nick; this.wins = wins; this.updated = updated;
        }
    }

    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Set<String> countedMatches = new LinkedHashSet<>();
    private String selfId = ""; // nunca sai da tabela local na poda

    public void setSelfId(String id) { selfId = id == null ? "" : id; }

    // ---------------- meu registro ----------------

    /** Garante que meu ID existe na tabela (começa com 0) e que o nickname
     *  exibido é o atual. Retorna true se algo mudou. */
    public boolean touchSelf(String myId, String nick, long now) {
        if (myId == null || myId.isEmpty()) return false;
        String clean = Game.sanitize(nick);
        Entry e = entries.get(myId);
        if (e == null) {
            entries.put(myId, new Entry(myId, clean, 0, now));
            return true;
        }
        if (!clean.equals(e.nick)) {
            e.nick = clean;
            e.updated = Math.max(e.updated, now);
            return true;
        }
        return false;
    }

    public int winsOf(String id) {
        Entry e = id == null ? null : entries.get(id);
        return e == null ? 0 : e.wins;
    }

    public Entry get(String id) { return id == null ? null : entries.get(id); }
    public int size() { return entries.size(); }

    /** Tabela ordenada: mais vitórias primeiro; empate, nickname A-Z. */
    public List<Entry> sorted() {
        List<Entry> out = new ArrayList<>(entries.values());
        Collections.sort(out, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) {
                if (b.wins != a.wins) return b.wins - a.wins;
                return a.nick.compareToIgnoreCase(b.nick);
            }
        });
        return out;
    }

    // ---------------- pontuação de partida ----------------

    public boolean alreadyCounted(String matchId) {
        return matchId != null && !matchId.isEmpty() && countedMatches.contains(matchId);
    }

    /** Marca a partida como contabilizada neste celular. Retorna false se já estava. */
    public boolean markCounted(String matchId) {
        if (matchId == null || matchId.isEmpty()) return false;
        boolean added = countedMatches.add(matchId);
        while (countedMatches.size() > MAX_COUNTED_MATCHES) {
            // remove o mais antigo (LinkedHashSet mantém ordem de inserção)
            countedMatches.remove(countedMatches.iterator().next());
        }
        return added;
    }

    /**
     * Soma +1 para o campeão de uma partida multiplayer — uma única vez por
     * partida (anti-duplicação pelo ID da partida). Só deve ser chamado pelo
     * celular do campeão, e nunca em treino contra IA.
     * Retorna true se o ponto foi somado agora.
     */
    public boolean awardChampion(String matchId, String championId, String championNick, long now) {
        if (championId == null || championId.isEmpty()) return false;
        if (!markCounted(matchId)) return false;
        touchSelf(championId, championNick, now);
        Entry e = entries.get(championId);
        e.wins += 1;
        e.updated = Math.max(e.updated, now);
        return true;
    }

    // ---------------- merge / sincronização ----------------

    /** Junta outra tabela nesta: maior vitórias vence; nickname mais recente vence.
     *  Retorna true se esta tabela mudou. */
    public boolean merge(Score other) {
        if (other == null) return false;
        boolean changed = false;
        for (Entry in : other.entries.values()) {
            if (in.id == null || in.id.isEmpty()) continue;
            Entry cur = entries.get(in.id);
            if (cur == null) {
                entries.put(in.id, new Entry(in.id, Game.sanitize(in.nick),
                    Math.max(0, in.wins), in.updated));
                changed = true;
            } else {
                if (in.wins > cur.wins) { cur.wins = in.wins; changed = true; }
                if (in.updated > cur.updated) {
                    String nick = Game.sanitize(in.nick);
                    if (!nick.equals(cur.nick)) { cur.nick = nick; changed = true; }
                    cur.updated = in.updated;
                }
            }
        }
        if (changed) prune(selfId);
        return changed;
    }

    /** Mantém no máximo MAX_STORED_ENTRIES (maiores pontuações + o próprio ID). */
    private void prune(String keepId) {
        if (entries.size() <= MAX_STORED_ENTRIES) return;
        List<Entry> sorted = sorted();
        Set<String> keep = new LinkedHashSet<>();
        for (int i = 0; i < sorted.size() && keep.size() < MAX_STORED_ENTRIES; i++)
            keep.add(sorted.get(i).id);
        if (keepId != null) keep.add(keepId);
        entries.keySet().retainAll(keep);
    }

    // ---------------- serialização ----------------
    // Formato: id,nickname,vitorias,atualizado;id,nickname,...  (nickname já
    // vem sanitizado, sem , ; |). Usado tanto na rede quanto no armazenamento.

    public String serialize() { return serializeEntries(sorted()); }

    /** Serializa para envio na rede: no máximo MAX_SYNC_ENTRIES, sempre
     *  incluindo o próprio jogador (para o ponto novo sempre propagar). */
    public String serializeForSync(String myId) {
        List<Entry> sorted = sorted();
        List<Entry> out = new ArrayList<>();
        boolean hasSelf = false;
        for (Entry e : sorted) {
            if (out.size() >= MAX_SYNC_ENTRIES) break;
            out.add(e);
            if (e.id.equals(myId)) hasSelf = true;
        }
        if (!hasSelf && myId != null) {
            Entry self = entries.get(myId);
            if (self != null) {
                if (out.size() >= MAX_SYNC_ENTRIES) out.remove(out.size() - 1);
                out.add(self);
            }
        }
        return serializeEntries(out);
    }

    private static String serializeEntries(List<Entry> list) {
        StringBuilder sb = new StringBuilder();
        for (Entry e : list) {
            if (sb.length() > 0) sb.append(';');
            sb.append(e.id).append(',').append(Game.sanitize(e.nick)).append(',')
              .append(e.wins).append(',').append(e.updated);
        }
        return sb.toString();
    }

    public static Score deserialize(String s) {
        Score score = new Score();
        if (s == null || s.isEmpty()) return score;
        for (String part : s.split(";", -1)) {
            if (part.isEmpty()) continue;
            String[] f = part.split(",", -1);
            if (f.length < 4) continue;
            String id = f[0].trim();
            if (id.isEmpty() || id.length() > 64) continue;
            int wins; long updated;
            try { wins = Integer.parseInt(f[2].trim()); } catch (Exception e) { wins = 0; }
            try { updated = Long.parseLong(f[3].trim()); } catch (Exception e) { updated = 0; }
            score.entries.put(id, new Entry(id, Game.sanitize(f[1]), Math.max(0, wins), updated));
        }
        return score;
    }

    public String serializeCounted() {
        StringBuilder sb = new StringBuilder();
        for (String id : countedMatches) {
            if (sb.length() > 0) sb.append(',');
            sb.append(id);
        }
        return sb.toString();
    }

    public void loadCounted(String s) {
        countedMatches.clear();
        if (s == null || s.isEmpty()) return;
        for (String id : s.split(",", -1))
            if (!id.trim().isEmpty()) countedMatches.add(id.trim());
        while (countedMatches.size() > MAX_COUNTED_MATCHES)
            countedMatches.remove(countedMatches.iterator().next());
    }
}
