package com.smartledger.app.autorecord;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 은행·간편결제 알림 문구에서 수입/지출, 금액, 상대방(상호명)을 뽑아낸다.
 * 안드로이드 API를 쓰지 않으므로 PC에서 단위 테스트할 수 있다.
 * 확실하지 않은 알림은 등록하지 않고 UNKNOWN으로 돌려보내 기록에만 남긴다.
 */
public final class NotificationParser {

    public enum Kind {
        INCOME,
        EXPENSE,
        /** 내 계좌끼리 옮긴 돈 (수입도 지출도 아님) */
        TRANSFER,
        /** 결제 취소: 원래 거래를 자동으로 찾지 못하므로 직접 확인 필요 */
        CANCELED,
        /** 광고·결제 예정·실패 등 돈이 움직이지 않은 알림 */
        IGNORED,
        /** 금액이나 입출금 방향을 알 수 없음 */
        UNKNOWN,
    }

    public static final class Result {
        public final Kind kind;
        public final int amount;
        public final String memo;
        public final String category;

        Result(Kind kind, int amount, String memo, String category) {
            this.kind = kind;
            this.amount = amount;
            this.memo = memo;
            this.category = category;
        }

        static Result of(Kind kind) {
            return new Result(kind, 0, "", "");
        }
    }

    private static final int MEMO_MAX = 40;

    private static final Pattern VERIFICATION =
        Pattern.compile("인증\\s*번호|인증\\s*코드|비밀번호|OTP", Pattern.CASE_INSENSITIVE);

    private static final Pattern NOT_A_TRANSACTION = Pattern.compile(
        "[(\\[]광고[)\\]]|이벤트|쿠폰|응모|당첨|받으세요|받아\\s*가|받아\\s*보세요|최대\\s*[0-9]" +
        "|예정|실패|거절|부족|한도\\s*초과|(?:송금|결제|입금|이체)\\s*요청|요청(?:하|했|이)"
    );

    /** 숫자 앞뒤로 날짜·계좌번호 기호가 붙지 않은 것만 금액 후보로 본다 */
    private static final Pattern NUMBER = Pattern.compile(
        "(?<![0-9,.\\-*/:])([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?![0-9]|,[0-9]|[.\\-*/:월일시분])\\s*(원)?"
    );
    private static final Pattern NOT_TX_AMOUNT_LABEL = Pattern.compile(
        "(?:잔액|잔고|누적|누계|할인|적립|수수료|한도|잔여)[^0-9\\s]{0,3}\\s*[:：]?\\s*$"
    );
    private static final Pattern DIRECTION_JUST_BEFORE =
        Pattern.compile("(?:입금|출금|결제|승인|이체|송금)(?:액|금액)?\\s*[:：]?\\s*$");

    private static final Pattern STRONG_DIRECTION = Pattern.compile("(입금)|(출금)");
    private static final Pattern WEAK_DIRECTION =
        Pattern.compile("(받았|받으셨|환급)|(결제|승인|송금|이체|보냈|사용|인출|납부)");
    /** '전기차충전소' 같은 상호명과 구분하기 위해 완료 표현까지 확인 */
    private static final Pattern TOP_UP = Pattern.compile("충전\s*(?:완료|했|됐|되|하였)");
    private static final Pattern SENT_TO_ME =
        Pattern.compile("님\\s*(?:이|으로부터|에게서)\\s.*(?:보냈|송금|이체)");

    private static final Pattern[] COUNTERPARTY = {
        // 스타벅스에서 4,500원 / 홍길동님에게 10,000원 / 홍길동님이 10,000원
        Pattern.compile("(\\S.{0,40}?)에서\\s*[0-9,]+\\s*원"),
        Pattern.compile("(\\S+?)\\s*님?\\s*(?:에게|께)\\s*[0-9,]+\\s*원"),
        Pattern.compile("(\\S+?)\\s*님\\s*(?:이|으로부터|에게서)\\s*[0-9,]+\\s*원"),
    };

    /** 토스: "내 우체국은행 통장 → 받는 사람" / "보낸 사람 → 내 신한은행 통장" */
    private static final Pattern ARROW = Pattern.compile("^(.+?)\\s*→\\s*(.+)$");
    private static final Pattern MY_ACCOUNT = Pattern.compile("^내\\s");

    private static final Pattern WEB_SENT = Pattern.compile("\\[?Web발신\\]?");

    private static final Pattern MEMO_NOISE = Pattern.compile(
        "\\[[^\\]]*\\]" +
        "|(?:잔액|잔고|누적|누계|한도|수수료)[^0-9\\s]{0,3}\\s*[:：]?\\s*-?[0-9,]+\\s*원?" +
        "|[0-9]{2,4}[./-][0-9]{1,2}[./-][0-9]{1,2}" +
        "|[0-9]{1,2}월\\s*[0-9]{1,2}일" +
        "|(?:오전|오후)?\\s*[0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?" +
        "|[0-9*xX]+(?:-[0-9*xX]+)+" +
        "|[가-힣]\\*+[가-힣]*(?:\\([0-9]+\\))?" +
        "|\\([0-9]{3,4}\\)" +
        "|₩?[0-9]{1,3}(?:,[0-9]{3})+\\s*원?[을를이가]?" +
        "|[0-9]+\\s*원[을를이가]?" +
        "|[0-9]{1,2}[./][0-9]{1,2}" +
        "|[0-9*]{5,}" +
        "|일시불|할부\\s*[0-9]+\\s*개월" +
        "|[₩￦]"
    );

    private static final String NOISE_WORDS =
        "입출금|입금|출금|결제|승인|자동|이체|송금|알림|안내|완료|내역|잔액|계좌|통장|거래|금액|일시|시간|사용" +
        "|체크카드|체크|은행|예금|저축|보통|스마트뱅킹|뱅킹|되었습니다|되었어요|됐습니다|됐어요|했습니다|하였습니다" +
        "|했어요|받았어요|받았습니다|보냈어요|보냈습니다|에서|으로|원을|원이|원";
    private static final Pattern MEMO_LABEL =
        Pattern.compile("^(?:내용|적요|가맹점|사용처|보낸\\s?분|받는\\s?분|받은\\s?분)\\s*[:：]\\s*");
    private static final Pattern EDGE_PUNCTUATION =
        Pattern.compile("^[\\s,.:：|/()~!\\-]+|[\\s,.:：|/(~!\\-]+$");
    private static final Pattern GREETING = Pattern.compile("^\\S+님[,\\s]+");

    private static final Pattern SHARED_APP_TITLE =
        Pattern.compile("^(신한|우체국|카카오페이)(?:은행|예금|예금보험)?(?:\\s*알림톡?)?$");
    private static final Pattern SHARED_APP_BODY = Pattern.compile(
        "^(?:\\[(신한|우체국|카카오페이)[^\\]]*\\]" +
        "|(신한|우체국|카카오페이)\\S*\\s.*?[0-9]{1,2}/[0-9]{1,2})"
    );

    private static final Pattern BANK_NAME = Pattern.compile("신한|우체국");

    private NotificationParser() {}

    /** 인증번호처럼 기록으로도 남기면 안 되는 알림 */
    public static boolean isVerificationMessage(String title, String body) {
        return VERIFICATION.matcher(join(title, body)).find();
    }

    /**
     * 문자·카카오톡처럼 여러 곳의 알림이 섞여 오는 앱에서 어느 계좌 알림인지 찾는다.
     * 일반 대화가 거래로 잡히지 않도록 발신자 이름이나 문구 첫머리가 은행 형식일 때만 인정한다.
     *
     * @return 계좌 이름, 금융 알림이 아니면 null
     */
    public static String detectAccount(String title, String body) {
        Matcher byTitle = SHARED_APP_TITLE.matcher(normalize(title));
        if (byTitle.find()) return byTitle.group(1);

        Matcher byBody = SHARED_APP_BODY.matcher(normalize(WEB_SENT.matcher(nonNull(body)).replaceAll(" ")));
        if (!byBody.find()) return null;
        return byBody.group(1) != null ? byBody.group(1) : byBody.group(2);
    }

    /**
     * 토스·삼성 월렛처럼 여러 계좌와 카드를 모아 알려주는 금융 앱에서 어느 계좌 알림인지 찾는다.
     * 대화가 섞이지 않으므로 문구 어디에 있는 은행 이름이든 인정한다.
     *
     * @return 계좌 이름, 은행 이름이 없거나 두 곳 이상이라 확실하지 않으면 null
     */
    public static String detectAccountInFinanceApp(String title, String body) {
        String text = join(title, body);
        String found = null;
        Matcher m = BANK_NAME.matcher(text);
        while (m.find()) {
            if (found != null && !found.equals(m.group())) return null;
            found = m.group();
        }
        if (found != null) return found;
        return text.contains("카카오페이") ? "카카오페이" : null;
    }

    /**
     * 은행·간편결제 이름이 하나도 없는 결제 알림인지 (삼성 월렛: "₩4,500 결제 완료" / "가맹점").
     * 이름이 섞여 애매하거나 결제가 아닌 알림(포인트, 교통카드 충전)은 false.
     */
    public static boolean isUnnamedWalletPayment(String title, String body) {
        String text = join(title, body);
        if (BANK_NAME.matcher(text).find() || text.contains("카카오페이")) return false;
        return nonNull(title).contains("결제");
    }

    /**
     * @param account       이 알림이 속한 계좌 (우체국 / 신한 / 카카오페이)
     * @param transferWords 상대방에 이 단어가 있으면 내 계좌 간 이체로 본다
     */
    public static Result parse(String account, String title, String body, List<String> transferWords) {
        String text = WEB_SENT.matcher(join(title, body)).replaceAll(" ").trim();
        if (text.isEmpty()) return Result.of(Kind.UNKNOWN);
        if (NOT_A_TRANSACTION.matcher(text).find()) return Result.of(Kind.IGNORED);

        // "입출금 알림" 제목이 입금/출금으로 잘못 읽히지 않도록 같은 길이로 가린다
        String directionText = text.replace("입출금", "   ");

        int[] found = findAmount(directionText);
        if (found == null) return Result.of(Kind.UNKNOWN);
        int amount = found[0];
        int amountStart = found[1];
        int amountEnd = found[2];

        String withoutAmount = text.substring(0, amountStart) + " " + text.substring(amountEnd);
        String memo = findCounterparty(account, normalize(body), withoutAmount);
        if (text.contains("취소")) return new Result(Kind.CANCELED, amount, memo, "");
        if (isOwnTransfer(account, text, memo, transferWords)) {
            return new Result(Kind.TRANSFER, amount, memo, "");
        }

        Kind kind = findDirection(directionText, amountStart, amountEnd);
        if (kind == null) return new Result(Kind.UNKNOWN, amount, memo, "");

        if (memo.isEmpty()) memo = account + (kind == Kind.INCOME ? " 입금" : " 출금");
        // 지출은 DB 트리거가 상호명을 보고 다시 분류한다 (schema_automation.sql)
        String category = kind == Kind.INCOME ? incomeCategory(text) : "기타지출";
        return new Result(kind, amount, memo, category);
    }

    /** @return {금액, 시작, 끝} 또는 null */
    private static int[] findAmount(String text) {
        int[] first = null;
        Matcher m = NUMBER.matcher(text);
        while (m.find()) {
            String before = text.substring(0, m.start());
            if (NOT_TX_AMOUNT_LABEL.matcher(before).find()) continue;

            String digits = m.group(1);
            boolean afterDirection = DIRECTION_JUST_BEFORE.matcher(before).find();
            boolean looksLikeMoney = m.group(2) != null || digits.contains(",");
            if (!looksLikeMoney && !(afterDirection && digits.length() >= 3)) continue;

            String plain = digits.replace(",", "");
            if (plain.length() > 10) continue;
            long value = Long.parseLong(plain);
            if (value <= 0 || value > Integer.MAX_VALUE) continue;

            int[] candidate = { (int) value, m.start(), m.end() };
            if (afterDirection) return candidate;
            if (first == null) first = candidate;
        }
        return first;
    }

    private static Kind findDirection(String text, int amountStart, int amountEnd) {
        Kind strong = nearest(STRONG_DIRECTION, text, amountStart, amountEnd);
        if (strong != null) return strong;
        if (SENT_TO_ME.matcher(text).find()) return Kind.INCOME;
        return nearest(WEAK_DIRECTION, text, amountStart, amountEnd);
    }

    /** 금액에서 가장 가까운 방향 단어 (group 1: 수입, group 2: 지출) */
    private static Kind nearest(Pattern direction, String text, int amountStart, int amountEnd) {
        Kind best = null;
        int bestDistance = Integer.MAX_VALUE;
        Matcher m = direction.matcher(text);
        while (m.find()) {
            int distance = m.end() <= amountStart ? amountStart - m.end() : m.start() - amountEnd;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = m.group(1) != null ? Kind.INCOME : Kind.EXPENSE;
            }
        }
        return best;
    }

    private static String findCounterparty(String account, String body, String withoutAmount) {
        Matcher arrow = ARROW.matcher(body);
        if (arrow.matches()) {
            boolean fromMe = MY_ACCOUNT.matcher(arrow.group(1)).find();
            boolean toMe = MY_ACCOUNT.matcher(arrow.group(2)).find();
            if (fromMe != toMe) {
                String memo = cleanMemo(account, fromMe ? arrow.group(2) : arrow.group(1));
                if (!memo.isEmpty()) return memo;
            }
        }
        for (Pattern pattern : COUNTERPARTY) {
            Matcher m = pattern.matcher(body);
            if (m.find()) {
                String memo = cleanMemo(account, m.group(1));
                if (!memo.isEmpty()) return memo;
            }
        }
        return cleanMemo(account, withoutAmount);
    }

    /** 날짜·계좌번호·금액·안내 문구를 지우고 남는 상대방 이름만 돌려준다 */
    private static String cleanMemo(String account, String raw) {
        String text = MEMO_NOISE.matcher(GREETING.matcher(raw).replaceFirst("")).replaceAll(" ");
        Pattern noiseToken = Pattern.compile("^(?:" + Pattern.quote(account) + "|" + NOISE_WORDS + ")+$");

        List<String> kept = new ArrayList<>();
        for (String token : normalize(text).split(" ")) {
            String word = MEMO_LABEL.matcher(token).replaceFirst("");
            word = EDGE_PUNCTUATION.matcher(word).replaceAll("");
            if (word.isEmpty() || noiseToken.matcher(word).matches()) continue;
            if (word.matches("내용|적요|가맹점|사용처|보낸분|받는분|받은분")) continue;
            kept.add(word);
        }
        String memo = String.join(" ", kept);
        return memo.length() > MEMO_MAX ? memo.substring(0, MEMO_MAX).trim() : memo;
    }

    private static boolean isOwnTransfer(
        String account,
        String text,
        String memo,
        List<String> transferWords
    ) {
        if (account.equals("카카오페이") && TOP_UP.matcher(text).find()) return true;
        String compactMemo = memo.replace(" ", "");
        for (String word : transferWords) {
            String compactWord = word.replace(" ", "");
            // 카카오페이 알림 속 '카카오페이'처럼 자기 자신을 가리키는 단어는 제외
            if (compactWord.isEmpty() || compactWord.contains(account)) continue;
            if (compactMemo.contains(compactWord)) return true;
        }
        return false;
    }

    private static String incomeCategory(String text) {
        if (text.contains("급여") || text.contains("월급") || text.contains("상여")) return "급여";
        if (text.contains("이자") || text.contains("배당")) return "금융수익";
        return "기타수입";
    }

    private static String join(String title, String body) {
        return normalize(nonNull(title) + " " + nonNull(body));
    }

    private static String normalize(String value) {
        return nonNull(value).replaceAll("[\\s\\u00A0\\u200B]+", " ").trim();
    }

    private static String nonNull(String value) {
        return value == null ? "" : value;
    }
}
