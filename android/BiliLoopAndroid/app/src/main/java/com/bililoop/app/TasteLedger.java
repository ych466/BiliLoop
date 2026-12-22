package com.bililoop.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * v2 taste ledger: facts stay in history, beliefs are counted here by code,
 * and the LLM only receives a compact view / writes narrative.
 *
 * This class never calls an LLM. It is deterministic and idempotent per round.
 */
final class TasteLedger {
    private TasteLedger() {}

    static final int VERSION = 2;

    static final String[] DOMAINS = {
            "知识科普", "科技数码", "历史人文", "游戏", "影视娱乐",
            "生活", "创意手作", "户外旅行", "其他"
    };
    static final String[] FORMATS = {
            "规则沙盒", "数据算账", "实物拆解", "知识讲解", "故事解说",
            "实拍体验", "清单盘点", "手艺展示", "实况反应", "教程步骤", "其他"
    };

    private static final String[] POS = {"strong_pos", "weak_pos", "conflict_pos"};
    private static final String[] NEG = {"strong_neg", "instant_neg", "swipe_neg", "unknown_neg"};

    // ------------------------------------------------------------------
    // Migration / idempotent backfill
    // ------------------------------------------------------------------

    static JSONObject ensure(JSONObject state) throws Exception {
        JSONObject taste = state.optJSONObject("taste");
        boolean fresh = false;
        if (taste == null || taste.optInt("version", 0) != VERSION) {
            taste = createTaste();
            fresh = true;
            state.put("taste", taste);
            if (state.optJSONObject("memory") != null) capNarrative(state.getJSONObject("memory"));
        }
        JSONArray applied = taste.optJSONArray("appliedRounds");
        if (applied == null) { applied = new JSONArray(); taste.put("appliedRounds", applied); }

        List<JSONObject> rounds = new ArrayList<>();
        JSONArray roundsArr = state.optJSONArray("rounds");
        if (roundsArr != null) {
            for (int i = 0; i < roundsArr.length(); i++) {
                JSONObject r = roundsArr.optJSONObject(i);
                if (r != null && allRated(r)) rounds.add(r);
            }
        }
        Collections.sort(rounds, (a, b) -> Integer.compare(JsonUtil.optInt(a, "number", 0), JsonUtil.optInt(b, "number", 0)));
        boolean changed = false;
        for (JSONObject r : rounds) {
            int n = JsonUtil.optInt(r, "number", 0);
            if (n > 0 && !containsInt(applied, n)) {
                applyRoundInternal(taste, r, n);
                applied.put(n);
                changed = true;
            }
        }
        if (changed || fresh) {
            int max = taste.optInt("lastAppliedRound", 0);
            for (int i = 0; i < applied.length(); i++) max = Math.max(max, applied.optInt(i, 0));
            taste.put("lastAppliedRound", max);
            prune(taste, max);
            if (state.optJSONObject("memory") != null) syncMemoryView(state);
            taste.put("updatedAt", System.currentTimeMillis());
            if (fresh) {
                taste.put("migratedFrom", "old memory traits / existing rounds");
                taste.put("createdAt", System.currentTimeMillis());
            }
        }
        return taste;
    }

    private static JSONObject createTaste() throws Exception {
        JSONObject t = new JSONObject();
        t.put("version", VERSION);
        t.put("beliefs", new JSONArray());
        t.put("appliedRounds", new JSONArray());
        t.put("lastAppliedRound", 0);
        return t;
    }

    private static boolean allRated(JSONObject round) {
        JSONArray its = round == null ? null : round.optJSONArray("items");
        if (its == null || its.length() == 0) return false;
        for (int i = 0; i < its.length(); i++) {
            JSONObject it = its.optJSONObject(i);
            Object v = it == null ? null : it.opt("verdict");
            if (!(v instanceof Number)) return false;
        }
        return true;
    }

    private static boolean containsInt(JSONArray arr, int n) {
        for (int i = 0; i < arr.length(); i++) if (arr.optInt(i, 0) == n) return true;
        return false;
    }

    // ------------------------------------------------------------------
    // Evidence grades
    // ------------------------------------------------------------------

    /** Compute the evidence grade for this item and store it on the item. */
    static String applyEvidenceGrade(JSONObject item) throws Exception {
        String g = evidenceFor(item);
        item.put("evidenceGrade", g);
        return g;
    }

    static String evidenceFor(JSONObject it) {
        int v = JsonUtil.optInt(it, "verdict", -1);
        if (v != 0 && v != 1) return "pending";
        boolean hasWatch = it.has("watchRatio") && !it.isNull("watchRatio")
                && it.optDouble("watchRatio", -1) >= 0 && !Double.isNaN(it.optDouble("watchRatio", -1));
        String c = it.optString("completion", "");
        boolean high = "full".equals(c) || "most".equals(c);
        if (v == 1) {
            if (!hasWatch) return "weak_pos";
            return high ? "strong_pos" : "conflict_pos";
        }
        String reaction = it.optString("reaction", "");
        if (hasWatch && high) return "strong_neg";
        if ("not_interested".equals(reaction)) return "swipe_neg";
        if (hasWatch) return "instant_neg";
        return "unknown_neg";
    }

    static double gradeWeight(String grade) {
        if ("strong_pos".equals(grade)) return 1.0;
        if ("weak_pos".equals(grade)) return 0.35;
        if ("conflict_pos".equals(grade)) return 0.15;
        if ("strong_neg".equals(grade)) return 0.8;
        if ("instant_neg".equals(grade)) return 0.35;
        if ("swipe_neg".equals(grade)) return 0.25;
        if ("unknown_neg".equals(grade)) return 0.2;
        return 0;
    }

    static boolean isPositive(String grade) {
        return "strong_pos".equals(grade) || "weak_pos".equals(grade) || "conflict_pos".equals(grade);
    }

    // ------------------------------------------------------------------
    // Facets + belief counting
    // ------------------------------------------------------------------

    static String canonicalDomain(String raw) {
        String s = raw == null ? "" : raw.trim();
        for (String v : DOMAINS) if (v.equals(s)) return v;
        if (s.isEmpty()) return "";
        if (s.contains("知识") || s.contains("科普") || s.contains("数理") || s.contains("物理") || s.contains("数学")) return "知识科普";
        if (s.contains("科技") || s.contains("数码") || s.contains("AI") || s.contains("程序") || s.contains("工程")) return "科技数码";
        if (s.contains("历史") || s.contains("人文") || s.contains("社会") || s.contains("文化")) return "历史人文";
        if (s.contains("游戏") || s.contains("电竞")) return "游戏";
        if (s.contains("影视") || s.contains("电影") || s.contains("综艺") || s.contains("娱乐")) return "影视娱乐";
        if (s.contains("旅行") || s.contains("户外")) return "户外旅行";
        if (s.contains("手作") || s.contains("创意") || s.contains("设计") || s.contains("艺术") || s.contains("手工")) return "创意手作";
        if (s.contains("生活") || s.contains("美食") || s.contains("萌宠") || s.contains("日常")) return "生活";
        return "其他";
    }

    static String canonicalFormat(String raw) {
        String s = raw == null ? "" : raw.trim();
        for (String v : FORMATS) if (v.equals(s)) return v;
        if (s.isEmpty()) return "";
        if (s.contains("沙盒") || s.contains("规则") || s.contains("模拟")) return "规则沙盒";
        if (s.contains("算账") || s.contains("数据") || s.contains("对比") || s.contains("算")) return "数据算账";
        if (s.contains("拆解") || s.contains("拆机") || s.contains("硬件")) return "实物拆解";
        if (s.contains("解说") || s.contains("讲解") || s.contains("科普") || s.contains("分析")) return "知识讲解";
        if (s.contains("故事") || s.contains("叙事") || s.contains("纪实")) return "故事解说";
        if (s.contains("实拍") || s.contains("探展") || s.contains("体验") || s.contains("出行")) return "实拍体验";
        if (s.contains("盘点") || s.contains("清单")) return "清单盘点";
        if (s.contains("手艺") || s.contains("修复") || s.contains("制作") || s.contains("手作")) return "手艺展示";
        if (s.contains("实况") || s.contains("反应") || s.contains("吐槽")) return "实况反应";
        if (s.contains("教程") || s.contains("步骤") || s.contains("教学")) return "教程步骤";
        return "其他";
    }

    private static final class Belief {
        JSONObject o;
        Belief(JSONObject o) { this.o = o; }
    }

    private static JSONObject beliefById(JSONObject taste, String id) {
        JSONArray arr = taste.optJSONArray("beliefs");
        if (arr == null) return null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject b = arr.optJSONObject(i);
            if (b != null && id.equals(b.optString("id", ""))) return b;
        }
        return null;
    }

    private static JSONObject getOrCreate(JSONObject taste, String kind, String key, String label) throws Exception {
        JSONArray arr = taste.optJSONArray("beliefs");
        if (arr == null) { arr = new JSONArray(); taste.put("beliefs", arr); }
        String id = kind + ":" + key.toLowerCase(Locale.ROOT);
        JSONObject b = beliefById(taste, id);
        if (b != null) return b;
        b = new JSONObject();
        b.put("id", id);
        b.put("kind", kind);
        b.put("key", key);
        b.put("label", label);
        b.put("status", "watch");
        b.put("trials", 0);
        b.put("strongPos", 0);
        b.put("weakPos", 0);
        b.put("conflictPos", 0);
        b.put("strongNeg", 0);
        b.put("instantNeg", 0);
        b.put("swipeNeg", 0);
        b.put("unknownNeg", 0);
        b.put("posWeight", 0.0);
        b.put("negWeight", 0.0);
        b.put("evidence", new JSONArray());
        arr.put(b);
        return b;
    }

    private static void applyRoundInternal(JSONObject taste, JSONObject round, int roundNumber) throws Exception {
        JSONArray items = round.optJSONArray("items");
        if (items == null) return;
        for (int i = 0; i < items.length(); i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            if (JsonUtil.optInt(it, "verdict", -1) < 0) continue;
            String grade = applyEvidenceGrade(it);
            if ("pending".equals(grade)) continue;
            String bvid = it.optString("bvid", "");
            String[] kinds = {"domain", "format", "topic"};
            String[] keys = {
                    canonicalDomain(it.optString("domain", "")),
                    canonicalFormat(it.optString("format", "")),
                    it.optString("topic", "").trim()
            };
            for (int k = 0; k < kinds.length; k++) {
                String key = keys[k];
                if (key.isEmpty() || "其他".equals(key)) continue;
                JSONObject b = getOrCreate(taste, kinds[k], key, key);
                addEvidence(b, roundNumber, bvid, grade);
            }
        }
    }

    private static void addEvidence(JSONObject b, int round, String bvid, String grade) throws Exception {
        JSONArray ev = b.optJSONArray("evidence");
        if (ev == null) { ev = new JSONArray(); b.put("evidence", ev); }
        // A round should never be applied twice; this is a second safety guard for weird legacy rounds.
        for (int i = ev.length() - 1; i >= 0; i--) {
            JSONObject old = ev.optJSONObject(i);
            if (old != null && old.optInt("round", -1) == round && bvid.equalsIgnoreCase(old.optString("bvid", ""))
                    && grade.equals(old.optString("grade", ""))) return;
        }
        JSONObject row = new JSONObject();
        row.put("round", round);
        row.put("bvid", bvid);
        row.put("grade", grade);
        row.put("weight", gradeWeight(grade));
        ev.put(row);
        while (ev.length() > 24) ev.remove(0);
        b.put("trials", b.optInt("trials", 0) + 1);
        double pos = b.optDouble("posWeight", 0), neg = b.optDouble("negWeight", 0);
        if ("strong_pos".equals(grade)) { b.put("strongPos", b.optInt("strongPos", 0) + 1); pos += gradeWeight(grade); }
        else if ("weak_pos".equals(grade)) { b.put("weakPos", b.optInt("weakPos", 0) + 1); pos += gradeWeight(grade); }
        else if ("conflict_pos".equals(grade)) { b.put("conflictPos", b.optInt("conflictPos", 0) + 1); pos += gradeWeight(grade); }
        else if ("strong_neg".equals(grade)) { b.put("strongNeg", b.optInt("strongNeg", 0) + 1); neg += gradeWeight(grade); }
        else if ("instant_neg".equals(grade)) { b.put("instantNeg", b.optInt("instantNeg", 0) + 1); neg += gradeWeight(grade); }
        else if ("swipe_neg".equals(grade)) { b.put("swipeNeg", b.optInt("swipeNeg", 0) + 1); neg += gradeWeight(grade); }
        else if ("unknown_neg".equals(grade)) { b.put("unknownNeg", b.optInt("unknownNeg", 0) + 1); neg += gradeWeight(grade); }
        b.put("posWeight", round4(pos));
        b.put("negWeight", round4(neg));
        b.put("lastTestedRound", Math.max(b.optInt("lastTestedRound", 0), round));
        b.put("posteriorLike", round4((1.0 + pos) / (10.0 + pos + neg)));
        recomputeStatus(b);
    }

    private static void recomputeStatus(JSONObject b) throws Exception {
        int sp = b.optInt("strongPos", 0);
        int wp = b.optInt("weakPos", 0);
        int sn = b.optInt("strongNeg", 0);
        double posW = b.optDouble("posWeight", 0);
        double negW = b.optDouble("negWeight", 0);
        int trials = b.optInt("trials", 0);
        int consecutiveNeg = 0;
        JSONArray ev = b.optJSONArray("evidence");
        if (ev != null) {
            for (int i = ev.length() - 1; i >= 0; i--) {
                JSONObject e = ev.optJSONObject(i);
                String g = e == null ? "" : e.optString("grade", "");
                if (isPositive(g)) break;
                consecutiveNeg++;
            }
        }
        String status;
        if (sp >= 2 && sp > sn) status = "trusted";
        else if ((sp >= 1 && sp >= sn) || (wp >= 2 && posW >= negW * 0.5)) status = "candidate";
        else if ((trials >= 3 && posW < negW) || (sn >= 2 && consecutiveNeg >= 2)) status = "parked";
        else status = "watch";
        b.put("status", status);
        b.put("strength", "trusted".equals(status) ? "强" : ("candidate".equals(status) ? "中" : "弱"));
    }

    private static double round4(double x) { return Math.round(x * 10000.0) / 10000.0; }

    static String kindLabel(String kind) {
        if ("domain".equals(kind)) return "领域";
        if ("format".equals(kind)) return "形式";
        if ("topic".equals(kind)) return "主题";
        return kind;
    }

    static String statusLabel(String s) {
        if ("trusted".equals(s)) return "可用";
        if ("candidate".equals(s)) return "待复现";
        if ("parked".equals(s)) return "暂停";
        if ("watch".equals(s)) return "观察";
        return s;
    }

    static String statementFor(JSONObject b) {
        String label = b.optString("label", "");
        String kind = kindLabel(b.optString("kind", ""));
        String status = b.optString("status", "watch");
        int sp = b.optInt("strongPos", 0), wp = b.optInt("weakPos", 0), tr = b.optInt("trials", 0);
        if ("trusted".equals(status))
            return kind + "「" + label + "」更可能喜欢：" + sp + " 次强正例 / 共 " + tr + " 次尝试（待小范围复现）";
        if ("candidate".equals(status))
            return kind + "「" + label + "」有正向信号，待复现：" + sp + " 次强正、 " + wp + " 次弱正 / 共 " + tr + " 次尝试";
        if ("parked".equals(status))
            return kind + "「" + label + "」近期无正向，先暂停作为延续方向（共 " + tr + " 次尝试）";
        return kind + "「" + label + "」仍在观察：共 " + tr + " 次尝试，强正 " + sp + " 次";
    }

    static String nextTestFor(String status) {
        if ("trusted".equals(status)) return "复制这个优势：只换一个变量（新 domain 或新 subject）复现一次。";
        if ("candidate".equals(status)) return "下一轮优先用 1 条 adjacent 复现；一次只改一个维度。";
        if ("parked".equals(status)) return "冷却 2–3 轮；除非有明确新角度，不作为 exploit；可做一次对照。";
        return "证据不足；可作探索/对照，不能当成用户偏好。";
    }

    private static int statusRank(String s) {
        if ("trusted".equals(s)) return 0;
        if ("candidate".equals(s)) return 1;
        if ("parked".equals(s)) return 2;
        return 3;
    }

    static List<JSONObject> sortedBeliefs(JSONObject taste) {
        List<JSONObject> out = new ArrayList<>();
        JSONArray arr = taste == null ? null : taste.optJSONArray("beliefs");
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            JSONObject b = arr.optJSONObject(i);
            if (b != null) out.add(b);
        }
        Collections.sort(out, (a, b) -> {
            int r = Integer.compare(statusRank(a.optString("status", "watch")), statusRank(b.optString("status", "watch")));
            if (r != 0) return r;
            int p = Double.compare(b.optDouble("posWeight", 0), a.optDouble("posWeight", 0));
            if (p != 0) return p;
            int l = Integer.compare(b.optInt("lastTestedRound", 0), a.optInt("lastTestedRound", 0));
            if (l != 0) return l;
            return Integer.compare(b.optInt("trials", 0), a.optInt("trials", 0));
        });
        return out;
    }

    private static void prune(JSONObject taste, int currentRound) throws Exception {
        List<JSONObject> sorted = sortedBeliefs(taste);
        JSONArray kept = new JSONArray();
        int active = 0, parked = 0, watch = 0;
        for (JSONObject b : sorted) {
            String s = b.optString("status", "watch");
            boolean keep;
            if ("trusted".equals(s) || "candidate".equals(s)) { keep = active < 8; if (keep) active++; }
            else if ("parked".equals(s)) { keep = parked < 12; if (keep) parked++; }
            else { keep = watch < 10 && b.optInt("lastTestedRound", 0) >= currentRound - 3; if (keep) watch++; }
            if (keep) kept.put(b);
        }
        taste.put("beliefs", kept);
    }

    // ------------------------------------------------------------------
    // Compact memory view (what the UI / old memoryBlock sees as "traits")
    // ------------------------------------------------------------------

    static void syncMemoryView(JSONObject state) throws Exception {
        JSONObject memory = state.optJSONObject("memory");
        if (memory == null) return;
        JSONObject taste = state.optJSONObject("taste");
        JSONArray out = new JSONArray();
        if (taste != null) {
            List<JSONObject> sorted = sortedBeliefs(taste);
            for (int i = 0; i < sorted.size() && i < 8; i++) {
                JSONObject b = sorted.get(i);
                int status = statusRank(b.optString("status", "watch"));
                if (status == 3 && i >= 4) continue; // watch is only a small fallback; don't flood the view
                JSONObject row = new JSONObject();
                row.put("statement", statementFor(b));
                row.put("scope", kindLabel(b.optString("kind", "")) + " · " + statusLabel(b.optString("status", "watch")));
                row.put("strength", b.optString("strength", "弱"));
                row.put("status", b.optString("status", "watch"));
                row.put("kind", b.optString("kind", ""));
                row.put("key", b.optString("key", ""));
                row.put("trials", b.optInt("trials", 0));
                row.put("strongPos", b.optInt("strongPos", 0));
                row.put("weakPos", b.optInt("weakPos", 0));
                row.put("lastTestedRound", b.optInt("lastTestedRound", 0));
                row.put("posteriorLike", b.optDouble("posteriorLike", 0));
                row.put("nextTest", nextTestFor(b.optString("status", "watch")));
                JSONArray er = new JSONArray();
                Set<Integer> seenRounds = new HashSet<>();
                JSONArray ev = b.optJSONArray("evidence");
                if (ev != null) for (int j = ev.length() - 1; j >= 0; j--) {
                    int r = ev.optJSONObject(j) == null ? 0 : ev.optJSONObject(j).optInt("round", 0);
                    if (r > 0 && seenRounds.add(r) && er.length() < 8) er.put(r);
                }
                row.put("evidenceRounds", er);
                out.put(row);
            }
        }
        memory.put("traits", out);
        memory.put("beliefVersion", VERSION);
    }

    private static void capNarrative(JSONObject memory) {
        capArray(memory, "openQuestions", 3);
        capArray(memory, "searchTips", 5);
        capArray(memory, "nextQueries", 4);
    }

    private static void capArray(JSONObject o, String key, int max) {
        try {
            JSONArray a = o.optJSONArray(key);
            if (a == null) return;
            while (a.length() > max) a.remove(a.length() - 1);
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------
    // Evidence / round statistics (dashboard + audit)
    // ------------------------------------------------------------------

    static JSONObject roundStats(JSONObject round) throws Exception {
        JSONObject s = new JSONObject();
        JSONArray items = round == null ? null : round.optJSONArray("items");
        int rated = 0, liked = 0, strongPos = 0, conflictPos = 0, strongNeg = 0, instantNeg = 0, swipeNeg = 0, watchKnown = 0;
        double brier = 0; int predCount = 0;
        if (items != null) for (int i = 0; i < items.length(); i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            int v = JsonUtil.optInt(it, "verdict", -1);
            if (v != 0 && v != 1) continue;
            rated++; liked += v;
            String g = it.optString("evidenceGrade", "");
            if (g.isEmpty()) g = applyEvidenceGrade(it);
            if ("strong_pos".equals(g)) strongPos++;
            else if ("conflict_pos".equals(g)) conflictPos++;
            else if ("strong_neg".equals(g)) strongNeg++;
            else if ("instant_neg".equals(g)) instantNeg++;
            else if ("swipe_neg".equals(g)) swipeNeg++;
            if (it.has("watchRatio") && !it.isNull("watchRatio")) watchKnown++;
            if (it.has("predictedLike")) { double p = it.optDouble("predictedLike", 0.5); brier += (p - v) * (p - v); predCount++; }
        }
        s.put("rated", rated); s.put("likes", liked); s.put("strongLikes", strongPos); s.put("conflictPos", conflictPos);
        s.put("strongNeg", strongNeg); s.put("instantNeg", instantNeg); s.put("swipeNeg", swipeNeg);
        s.put("watchKnown", watchKnown);
        s.put("watchCoverage", rated == 0 ? 0 : round4((double) watchKnown / rated));
        if (predCount > 0) s.put("predictionBrier", round4(brier / predCount));
        return s;
    }

    // ------------------------------------------------------------------
    // Dynamic experiment plan / mode budget
    // ------------------------------------------------------------------

    static JSONObject buildPlan(JSONObject state, int roundNumber, JSONObject settings) throws Exception {
        JSONObject plan = new JSONObject();
        plan.put("version", 2);
        plan.put("round", roundNumber);
        String level = settings == null ? "balanced" : settings.optString("explorationMode", "balanced");
        JSONArray slots = new JSONArray();
        String question;
        JSONObject focus = null;
        JSONObject taste = state == null ? null : state.optJSONObject("taste");
        List<JSONObject> sorted = taste == null ? new ArrayList<>() : sortedBeliefs(taste);
        List<JSONObject> trusted = new ArrayList<>(), candidates = new ArrayList<>(), parked = new ArrayList<>(), watching = new ArrayList<>();
        for (JSONObject b : sorted) {
            String st = b.optString("status", "watch");
            if ("trusted".equals(st)) trusted.add(b);
            else if ("candidate".equals(st)) candidates.add(b);
            else if ("parked".equals(st)) parked.add(b);
            else watching.add(b);
        }
        if (!trusted.isEmpty()) focus = trusted.get(0);
        else if (!candidates.isEmpty()) focus = candidates.get(0);
        else if (!parked.isEmpty()) focus = parked.get(0);
        else if (!watching.isEmpty()) focus = watching.get(0);

        if (roundNumber <= 1) {
            for (int i = 0; i < 5; i++) slots.put("probe");
            question = "第 1 轮冷启动：用 5 条广谱探针了解基本口味，不假定用户会喜欢什么。";
        } else {
            int exploreQty = "conservative".equals(level) ? 1 : ("curious".equals(level) ? 3 : 2);
            int exploitQty = 0;
            if (!trusted.isEmpty()) {
                if ("conservative".equals(level)) exploitQty = Math.min(3, trusted.size());
                else if ("curious".equals(level)) exploitQty = 1;
                else exploitQty = Math.min(2, trusted.size());
            }
            int adjacentQty = 5 - exploreQty - exploitQty;
            if (adjacentQty < 1) { adjacentQty = 1; if (exploitQty > 0) exploitQty--; else exploreQty--; }
            for (int i = 0; i < exploitQty; i++) slots.put("exploit");
            for (int i = 0; i < adjacentQty; i++) slots.put("adjacent");
            for (int i = 0; i < exploreQty; i++) slots.put("explore");
            if (focus == null) question = "在证据不足处做一个只改一个变量的对照，确认一种内容形式或领域是否值得继续。";
            else if ("trusted".equals(focus.optString("status")))
                question = "复现「" + focus.optString("label") + "」这个已可用信念：只换一个变量，看它是否稳定。";
            else if ("candidate".equals(focus.optString("status")))
                question = "验证「" + focus.optString("label") + "」是偶发还是可复现的偏好：做一次只改一个变量的边界测试。";
            else if ("parked".equals(focus.optString("status")))
                question = "为暂停的「" + focus.optString("label") + "」找一个真正不同的角度，分清是形式疲劳还是题材问题。";
            else question = "当前没有可信偏好：「" + focus.optString("label") + "」只是观察，做对照而不是继续押注。";
        }
        JSONArray methodSlots = settings == null ? null : settings.optJSONArray("methodModeSlots");
        if (roundNumber > 1 && methodSlots != null && methodSlots.length() == 5) {
            JSONArray chosen = new JSONArray();
            for (int i = 0; i < 5; i++) {
                String m = methodSlots.optString(i, "adjacent");
                // "exploit" needs an actually trusted belief; otherwise the mode cannot be implemented.
                if ("exploit".equals(m) && trusted.isEmpty()) m = "adjacent";
                if (!("exploit".equals(m) || "adjacent".equals(m) || "explore".equals(m) || "probe".equals(m)))
                    m = "adjacent";
                chosen.put(m);
            }
            slots = chosen;
        }
        plan.put("modeSlots", slots);
        plan.put("question", question);
        plan.put("explorationLevel", level);
        plan.put("methodId", settings == null ? "" : settings.optString("methodId", ""));
        if (focus != null) {
            plan.put("focusBeliefId", focus.optString("id", ""));
            plan.put("focusLabel", focus.optString("label", ""));
            plan.put("focusStatus", focus.optString("status", "watch"));
        }
        return plan;
    }

    static List<String> modesFromPlan(JSONObject plan) {
        List<String> out = new ArrayList<>();
        JSONArray slots = plan == null ? null : plan.optJSONArray("modeSlots");
        if (slots != null) for (int i = 0; i < slots.length(); i++) {
            String m = slots.optString(i, "");
            if (!m.isEmpty()) out.add(m);
        }
        return out;
    }
}
