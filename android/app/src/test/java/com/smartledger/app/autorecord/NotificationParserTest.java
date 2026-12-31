package com.smartledger.app.autorecord;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.smartledger.app.autorecord.NotificationParser.Kind;
import com.smartledger.app.autorecord.NotificationParser.Result;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/**
 * 문구는 모두 일반적인 은행 알림 형식을 본떠 지어낸 것이다.
 * 실제 알림을 확보하면 이름·계좌번호를 가린 뒤 여기에 추가한다.
 */
public class NotificationParserTest {

    private static final List<String> TRANSFER_WORDS = Arrays.asList("카카오페이", "신한은행", "우체국예금", "김가계");

    private static Result parse(String account, String title, String body) {
        return NotificationParser.parse(account, title, body, TRANSFER_WORDS);
    }

    private static void assertTx(Result r, Kind kind, int amount, String memo) {
        assertEquals(kind, r.kind);
        assertEquals(amount, r.amount);
        assertEquals(memo, r.memo);
    }

    @Test
    public void bankWithdrawal() {
        Result r = parse("신한", "입출금 알림", "11/28 14:05 110-***-123456 출금 12,500원 잔액 1,234,567원 김밥천국");
        assertTx(r, Kind.EXPENSE, 12500, "김밥천국");
        assertEquals("기타지출", r.category);
    }

    @Test
    public void bankDeposit() {
        Result r = parse("우체국", "우체국예금", "[입금] 50,000원\n이몽룡\n잔액 80,000원\n2026-11-28 09:10");
        assertTx(r, Kind.INCOME, 50000, "이몽룡");
        assertEquals("기타수입", r.category);
    }

    @Test
    public void balanceBeforeAmountIsNotUsed() {
        assertTx(parse("신한", "신한은행", "잔액 900,000원 출금 3,000원 다이소"), Kind.EXPENSE, 3000, "다이소");
    }

    @Test
    public void amountWithoutWon() {
        assertTx(parse("우체국", "", "우체국 11/28 14:05 출금 8,900 올리브영 잔액 10,000"), Kind.EXPENSE, 8900, "올리브영");
        assertTx(parse("우체국", "", "출금 500 자판기"), Kind.EXPENSE, 500, "자판기");
    }

    @Test
    public void salaryAndInterestCategories() {
        Result salary = parse("신한", "신한은행", "급여이체 입금 2,500,000원 주식회사한빛");
        assertEquals(Kind.INCOME, salary.kind);
        assertEquals(2500000, salary.amount);
        assertEquals("급여", salary.category);
        assertEquals("금융수익", parse("우체국", "", "입금 1,234원 예금이자").category);
    }

    @Test
    public void payAppSentences() {
        assertTx(parse("카카오페이", "카카오페이", "스타벅스 강남점에서 4,500원을 결제했어요"), Kind.EXPENSE, 4500, "스타벅스 강남점");
        assertTx(parse("카카오페이", "결제 완료", "이자카야봄에서 32,000원 결제"), Kind.EXPENSE, 32000, "이자카야봄");
        assertTx(parse("카카오페이", "송금", "성춘향님에게 10,000원을 보냈어요"), Kind.EXPENSE, 10000, "성춘향");
        assertTx(parse("카카오페이", "송금", "이몽룡님이 20,000원을 보냈어요"), Kind.INCOME, 20000, "이몽룡");
        assertTx(parse("카카오페이", "송금", "이몽룡님에게서 20,000원을 받았어요"), Kind.INCOME, 20000, "이몽룡");
    }

    @Test
    public void onlyUnnamedWalletPaymentsGoToDefaultAccount() {
        assertTrue(NotificationParser.isUnnamedWalletPayment("₩4,500 결제 완료", "이마트24 테스트점"));
        assertFalse(NotificationParser.isUnnamedWalletPayment("₩12,000 결제 완료", "신한카드 우체국"));
        assertFalse(NotificationParser.isUnnamedWalletPayment("₩3,000 결제 완료", "신한카드"));
        assertFalse(NotificationParser.isUnnamedWalletPayment("포인트 500원 적립", "삼성 월렛"));
        assertFalse(NotificationParser.isUnnamedWalletPayment("교통카드 10,000원 충전", "티머니"));
    }

    @Test
    public void walletAndTossMemosKeepOnlyCounterparty() {
        Result wallet = NotificationParser.parse("우체국", "₩4,500 결제 완료", "이마트24 테스트점", java.util.Collections.<String>emptyList());
        assertEquals(Kind.EXPENSE, wallet.kind);
        assertEquals(4500, wallet.amount);
        assertEquals("이마트24 테스트점", wallet.memo);

        Result sent = NotificationParser.parse("우체국", "43,790원 출금", "내 우체국은행 통장 → 토스 홍길동", java.util.Collections.<String>emptyList());
        assertEquals(Kind.EXPENSE, sent.kind);
        assertEquals("토스 홍길동", sent.memo);

        Result received = NotificationParser.parse("신한", "10,000원 입금", "홍길동 → 내 신한은행 통장", java.util.Collections.<String>emptyList());
        assertEquals(Kind.INCOME, received.kind);
        assertEquals("홍길동", received.memo);
    }

    @Test
    public void ownTransfersAreNotIncomeOrExpense() {
        assertEquals(Kind.TRANSFER, parse("신한", "신한은행", "출금 30,000원 카카오페이 잔액 1,000원").kind);
        assertEquals(Kind.TRANSFER, parse("카카오페이", "충전 완료", "신한은행 계좌에서 30,000원을 충전했어요").kind);
        assertEquals(Kind.TRANSFER, parse("우체국", "우체국", "입금 100,000원 김가계 잔액 200,000원").kind);
        assertEquals(Kind.EXPENSE, parse("카카오페이", "결제 완료", "전기차충전소에서 8,000원 결제").kind);
        // 카카오페이 자기 알림의 '카카오페이'는 이체가 아니다
        assertEquals(Kind.EXPENSE, parse("카카오페이", "카카오페이", "편의점에서 1,500원 결제").kind);
    }

    @Test
    public void cardBillFromOtherBankStaysExpense() {
        assertTx(parse("우체국", "우체국", "출금 250,000원 신한카드 잔액 1,000원"), Kind.EXPENSE, 250000, "신한카드");
    }

    @Test
    public void cancelIsNotRecorded() {
        assertEquals(Kind.CANCELED, parse("카카오페이", "결제 취소", "스타벅스에서 4,500원 결제가 취소됐어요").kind);
    }

    @Test
    public void nonTransactionsAreIgnored() {
        assertEquals(Kind.IGNORED, parse("신한", "(광고) 신한은행", "지금 입금하면 10,000원").kind);
        assertEquals(Kind.IGNORED, parse("카카오페이", "카카오페이", "결제하고 최대 5,000원 받으세요").kind);
        assertEquals(Kind.IGNORED, parse("신한", "자동이체", "내일 55,000원 출금 예정입니다").kind);
        assertEquals(Kind.IGNORED, parse("신한", "출금 실패", "잔액 부족으로 10,000원 출금되지 않았습니다").kind);
        assertEquals(Kind.IGNORED, parse("카카오페이", "송금 요청", "이몽룡님이 10,000원을 요청했어요").kind);
    }

    @Test
    public void unknownWhenAmountOrDirectionMissing() {
        assertEquals(Kind.UNKNOWN, parse("신한", "신한은행", "앱이 업데이트되었습니다").kind);
        assertEquals(Kind.UNKNOWN, parse("신한", "신한은행", "이번 달 리포트 120,000원").kind);
        assertEquals(Kind.UNKNOWN, parse("신한", null, null).kind);
    }

    @Test
    public void memoFallsBackWhenCounterpartyMissing() {
        assertTx(parse("신한", "신한은행", "출금 7,000원 잔액 3,000원"), Kind.EXPENSE, 7000, "신한 출금");
    }

    @Test
    public void sharedAppAccountDetection() {
        assertEquals("신한", NotificationParser.detectAccount("신한은행", "입금 1,000원"));
        assertEquals("우체국", NotificationParser.detectAccount("1588-1900", "[Web발신]\n[우체국] 출금 1,000원"));
        assertEquals("신한", NotificationParser.detectAccount("1577-8000", "[Web발신] 신한 11/28 14:05 출금 1,000원"));
        // 일반 대화는 거래가 아니다
        assertNull(NotificationParser.detectAccount("엄마", "신한으로 50,000원 입금했어"));
        assertNull(NotificationParser.detectAccount("신한 영업팀 김대리", "점심값 9,000원 송금 부탁해요"));
    }

    @Test
    public void financeAppAccountDetection() {
        assertEquals("신한", NotificationParser.detectAccountInFinanceApp("삼성 월렛", "신한카드 4,500원 결제 스타벅스"));
        assertEquals("우체국", NotificationParser.detectAccountInFinanceApp("3,000원 출금", "내 우체국 통장 다이소"));
        assertEquals("카카오페이", NotificationParser.detectAccountInFinanceApp("토스", "카카오페이에서 1,000원 결제"));
        // 은행이 함께 있으면 카카오페이는 상대방이다
        assertEquals("신한", NotificationParser.detectAccountInFinanceApp("토스", "신한 30,000원 출금 카카오페이"));
        assertNull(NotificationParser.detectAccountInFinanceApp("토스", "우체국 250,000원 출금 신한카드"));
        assertNull(NotificationParser.detectAccountInFinanceApp("토스", "4,500원 결제 스타벅스"));
    }

    @Test
    public void verificationMessagesAreDetected() {
        assertTrue(NotificationParser.isVerificationMessage("신한은행", "[신한은행] 인증번호 123456"));
        assertFalse(NotificationParser.isVerificationMessage("신한은행", "출금 1,000원"));
    }
}
