package com.moon.ball;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Client-side spell suggestion: known-typo map + edit-distance against a small vocab. */
public final class Spell {
    private Spell() {}

    public static final class Hit {
        public final String typo;
        public final String correction;
        Hit(String t, String c) { typo = t; correction = c; }
    }

    private static final Map<String, String> TYPOS = new HashMap<>();
    private static final Set<String> VOCAB = new HashSet<>();
    private static final Pattern WORD = Pattern.compile("[A-Za-z][A-Za-z']*");

    static {
        String[][] pairs = {
            {"serch","search"},{"saerch","search"},{"serach","search"},{"searh","search"},
            {"srch","search"},{"seach","search"},{"searc","search"},{"searchh","search"},
            {"opne","open"},{"opem","open"},{"opn","open"},{"openm","open"},
            {"fiels","files"},{"filez","files"},{"fies","files"},{"flie","file"},
            {"taks","tasks"},{"taskz","tasks"},{"tassk","tasks"},{"tak","task"},
            {"cod","code"},{"coed","code"},{"codee","code"},{"cde","code"},
            {"apss","apps"},{"appz","apps"},{"aps","apps"},{"aaps","apps"},
            {"chek","check"},{"chck","check"},{"ceck","check"},{"checkk","check"},
            {"batery","battery"},{"battrey","battery"},{"battry","battery"},{"bater","battery"},
            {"scren","screen"},{"screan","screen"},{"screnn","screen"},{"screensot","screenshot"},
            {"instal","install"},{"isntall","install"},{"instll","install"},
            {"downlaod","download"},{"dowload","download"},{"downlod","download"},
            {"delte","delete"},{"delet","delete"},{"dleete","delete"},
            {"creat","create"},{"craete","create"},{"crete","create"},
            {"wirte","write"},{"wriet","write"},{"writ","write"},
            {"raed","read"},{"reed","read"},{"rread","read"},
            {"hlep","help"},{"hepl","help"},{"hellp","help"},
            {"plese","please"},{"plz","please"},{"pleas","please"},{"pls","please"},
            {"helo","hello"},{"helllo","hello"},{"hii","hi"},{"heyya","hey"},
            {"wat","what"},{"waht","what"},{"wht","what"},{"wen","when"},{"whn","when"},
            {"wher","where"},{"wheree","where"},{"hwo","how"},{"hw","how"},{"wy","why"},
            {"yuo","you"},{"yu","you"},{"uo","you"},{"caan","can"},{"cna","can"},
            {"mooon","moon"},{"mon","moon"},{"mmon","moon"},
            {"termuxx","termux"},{"termx","termux"},{"tremux","termux"},
            {"phne","phone"},{"phnoe","phone"},{"fone","phone"},
            {"mesage","message"},{"messge","message"},{"msg","message"},
            {"wether","weather"},{"weater","weather"},{"wheather","weather"},
            {"tiem","time"},{"tme","time"},{"daet","date"},{"dtae","date"},
            {"remidn","remind"},{"remider","reminder"},{"remindr","reminder"},
            {"photp","photo"},{"phto","photo"},{"pictur","picture"},{"picure","picture"},
            {"musc","music"},{"muisc","music"},{"plau","play"},{"paly","play"},
            {"stpo","stop"},{"sotp","stop"},{"strat","start"},{"sttart","start"},
            {"bulid","build"},{"biuld","build"},{"buildd","build"},
            {"fiz","fix"},{"fxi","fix"},{"eror","error"},{"errror","error"},{"erorr","error"},
            {"updat","update"},{"updte","update"},{"updaet","update"},
            {"setings","settings"},{"setttings","settings"},{"seetings","settings"},
            {"volum","volume"},{"volme","volume"},{"alaram","alarm"},{"alrm","alarm"},
            {"timr","timer"},{"tiemr","timer"},{"calender","calendar"},{"calandar","calendar"},
            {"emial","email"},{"eamil","email"},{"texr","text"},{"txtt","text"},
            {"sned","send"},{"sedn","send"},{"sav","save"},{"svae","save"},
            {"cpy","copy"},{"coyp","copy"},{"mov","move"},{"mvoe","move"},
            {"renam","rename"},{"reanme","rename"},{"pythn","python"},{"pyhton","python"},
            {"scritp","script"},{"sript","script"},{"rot","root"},{"rooot","root"},
            {"shel","shell"},{"sehll","shell"},{"comand","command"},{"commad","command"},
            {"googel","google"},{"gogle","google"},{"chrom","chrome"},{"chorme","chrome"},
            {"facebok","facebook"},{"facbook","facebook"},{"youtub","youtube"},{"yotube","youtube"},
            {"instgram","instagram"},{"instragram","instagram"},
            {"notifcation","notification"},{"notificaton","notification"},
            {"recodr","record"},{"voic","voice"},{"vioce","voice"},
            {"runing","running"},{"runn","run"},{"rnu","run"},
            {"shwo","show"},{"sohw","show"},{"fnd","find"},{"fidn","find"},
            {"lst","list"},{"lsit","list"},{"shut","shut"},{"restrat","restart"},
            {"shutdwon","shutdown"},{"powr","power"},{"wifi","wifi"},
            {"blutooth","bluetooth"},{"bluetoth","bluetooth"},
            {"brighness","brightness"},{"brightnes","brightness"},
            {"netwrk","network"},{"internt","internet"},{"connet","connect"},
            {"conection","connection"},{"disconnet","disconnect"},
            {"thnaks","thanks"},{"thnak","thank"},{"thankyou","thank you"},
            {"gud","good"},{"goood","good"},{"grate","great"},
            {"tomorow","tomorrow"},{"tommorow","tomorrow"},{"yestarday","yesterday"},
            {"mornign","morning"},{"nightt","night"},{"todya","today"},
            {"adress","address"},{"addres","address"},{"locaton","location"},
            {"nearbyy","nearby"},{"restaurent","restaurant"},{"restraunt","restaurant"},
            {"mony","money"},{"mone","money"},{"pric","price"},{"prise","price"},
            {"byu","buy"},{"oder","order"},{"ordr","order"},
            {"applicaton","application"},{"applcation","application"},
            {"jobz","jobs"},{"wrk","work"},{"wrok","work"},
            {"brainn","brain"},{"brin","brain"},{"servee","server"},{"servr","server"},
            {"onlien","online"},{"ofline","offline"},{"offlien","offline"},
            {"anroid","android"},{"andriod","android"},{"motoo","moto"},
            {"zipfile","zip file"},{"unizp","unzip"},{"extrct","extract"},
            {"decompiel","decompile"},{"recompiel","recompile"},
            {"accesibility","accessibility"},{"acessibility","accessibility"},
            {"notifcations","notifications"},{"permision","permission"},
            {"permisison","permission"},{"overaly","overlay"},{"overly","overlay"},
        };
        for (String[] p : pairs) TYPOS.put(p[0], p[1]);
        String[] vocab = {
            "search","open","files","file","tasks","task","code","apps","app","check",
            "battery","screen","screenshot","install","download","delete","create","write",
            "read","help","please","hello","hi","hey","what","when","where","how","why",
            "you","can","moon","termux","phone","message","call","weather","time","date",
            "remind","reminder","note","photo","picture","music","play","stop","start",
            "build","fix","error","update","settings","wifi","bluetooth","volume",
            "brightness","alarm","timer","calendar","email","text","send","save","copy",
            "move","rename","zip","apk","python","java","script","root","shell","command",
            "google","chrome","facebook","youtube","instagram","notification","notifications",
            "record","voice","run","running","show","find","list","restart","shutdown",
            "power","network","internet","connect","connection","disconnect","thanks",
            "thank","good","great","tomorrow","yesterday","morning","night","today",
            "address","location","nearby","restaurant","money","price","buy","order",
            "application","jobs","job","work","brain","server","online","offline",
            "android","moto","unzip","extract","decompile","recompile","accessibility",
            "permission","overlay","the","and","for","with","this","that","from","have",
            "your","yours","mine","all","any","are","was","were","will","would","should",
            "could","about","into","over","under","again","then","than","them","they",
            "there","here","just","like","want","need","make","made","take","give","tell",
            "know","think","look","see","get","got","put","let","say","said","one","two",
            "new","old","big","small","first","last","next","back","down","off","out",
            "turn","keep","try","use","using","used","work","working","done","ready",
            "serve","serving","chat","talk","ask","answer","question","idea","ideas",
            "folder","folders","download","downloads","document","documents","image",
            "images","video","videos","song","songs","name","named","number","numbers",
            "person","people","home","house","car","food","eat","drink","sleep","wake",
            "ball","floating","popup","window","button","buttons","tap","click","drag",
            "dark","black","white","green","purple","silver","glossy","smile","eyes",
            "mode","modes","spell","spelling","correct","wrong","right","true","false",
            "yes","no","ok","okay","sure","maybe","later","now","soon","always","never",
            "every","each","other","another","same","different","more","less","much",
            "many","some","none","only","also","very","too","well","way","thing","things",
            "something","anything","nothing","everything","someone","anyone","everyone",
            "little","rock","arkansas","professor","king","love","like","hate","feel",
            "feeling","happy","sad","tired","hungry","busy","free","easy","hard","fast",
            "slow","quick","simple","real","really","actually","probably","maybe",
            "system","device","storage","memory","data","info","information","detail",
            "details","version","size","large","huge","tiny","full","empty","clean",
            "clear","remove","removed","add","added","change","changed","edit","edited",
            "view","views","page","pages","site","website","link","links","browser",
            "history","recent","favorite","favorites","share","shared","send","sent",
            "receive","received","reply","replied","forward","archive","trash","spam",
            "inbox","draft","drafts","contact","contacts","group","groups","channel",
            "channels","post","posts","story","stories","reel","reels","live","stream",
            "watch","watching","listen","listening","speak","speaking","hear","hearing",
            "language","english","translate","translation","word","words","sentence",
            "paragraph","story","stories","book","books","read","reading","write",
            "writing","learn","learning","teach","teaching","study","studying","school",
            "college","class","classes","lesson","lessons","test","tests","exam","exams",
            "health","doctor","hospital","medicine","pain","sick","ill","wellness",
            "exercise","workout","walk","walking","run","running","drive","driving",
            "ride","riding","travel","trip","trips","flight","flights","hotel","hotels",
            "ticket","tickets","event","events","movie","movies","show","shows","game",
            "games","sport","sports","team","teams","player","players","win","won",
            "lose","lost","score","scores","point","points","level","levels","stage",
            "stages","step","steps","process","processes","method","methods","way","ways",
            "result","results","output","input","inputs","error","errors","warning",
            "warnings","problem","problems","issue","issues","bug","bugs","crash",
            "crashed","freeze","frozen","stuck","broken","break","breaking","repair",
            "repairs","replace","replacement","upgrade","upgrades","downgrade","flash",
            "flashing","boot","booting","reboot","rebooting","kernel","kernels","module",
            "modules","driver","drivers","firmware","hardware","software","program",
            "programs","tool","tools","utility","utilities","feature","features",
            "option","options","preference","preferences","config","configuration",
            "setup","install","installation","uninstall","remove","removal","enable",
            "enabled","disable","disabled","activate","activated","deactivate","grant",
            "granted","deny","denied","allow","allowed","block","blocked","unblock",
            "security","secure","safe","safety","private","privacy","public","password",
            "passwords","login","logout","account","accounts","user","users","admin",
            "guest","profile","profiles","avatar","avatars","icon","icons","theme",
            "themes","color","colors","font","fonts","layout","layouts","design",
            "designs","style","styles","shape","shapes","round","square","circle",
            "circles","line","lines","border","borders","shadow","shadows","effect",
            "effects","animation","animations","animate","animated","bounce","bouncing",
            "squash","tilt","blink","blinking","look","looking","peek","peeking","hide",
            "hiding","hidden","show","showing","visible","invisible","appear","disappear",
        };
        for (String v : vocab) VOCAB.add(v);
    }

    /** First likely typo in text, or null. */
    public static Hit find(String text) {
        if (text == null) return null;
        Matcher m = WORD.matcher(text);
        while (m.find()) {
            String raw = m.group();
            String w = raw.toLowerCase();
            if (w.length() < 3) continue;
            String known = TYPOS.get(w);
            if (known != null) return new Hit(raw, known);
            if (VOCAB.contains(w)) continue;
            if (w.length() < 4) continue;
            // Skip likely proper names: Capitalized and not sentence start is hard to
            // tell here, so only edit-distance-match all-lowercase words.
            if (!raw.equals(w)) continue;
            String best = null;
            int bestDist = Integer.MAX_VALUE;
            int maxDist = w.length() >= 7 ? 2 : 1;
            for (String v : VOCAB) {
                if (Math.abs(v.length() - w.length()) > maxDist) continue;
                if (v.charAt(0) != w.charAt(0)) continue;
                int d = distance(w, v, maxDist);
                if (d < bestDist) { bestDist = d; best = v; if (d == 1) break; }
            }
            if (best != null && bestDist <= maxDist) return new Hit(raw, best);
        }
        return null;
    }

    /** Replace first whole-word occurrence of typo with correction, keeping capital. */
    public static String apply(String text, Hit hit) {
        if (text == null || hit == null) return text;
        Pattern p = Pattern.compile("(?i)\\b" + Pattern.quote(hit.typo) + "\\b");
        Matcher m = p.matcher(text);
        if (!m.find()) return text;
        String corr = hit.correction;
        if (!hit.typo.isEmpty() && Character.isUpperCase(hit.typo.charAt(0))
                && !corr.isEmpty()) {
            corr = Character.toUpperCase(corr.charAt(0)) + corr.substring(1);
        }
        return text.substring(0, m.start()) + corr + text.substring(m.end());
    }

    private static int distance(String a, String b, int cap) {
        int n = a.length(), m = b.length();
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            int rowMin = cur[0];
            for (int j = 1; j <= m; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + cost);
                // transposition, e.g. serch -> search is insertion; opne -> open
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2)
                        && a.charAt(i - 2) == b.charAt(j - 1)) {
                    cur[j] = Math.min(cur[j], prev[j - 1]);
                }
                rowMin = Math.min(rowMin, cur[j]);
            }
            if (rowMin > cap) return cap + 1;
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[m];
    }
}
