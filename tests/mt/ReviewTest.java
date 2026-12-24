package app.hibiki;

import static app.hibiki.NativeMt.Review.*;

/** Model-independent selection checks. These should run on a plain JVM without JNI. */
public final class ReviewTest {
    private static int n;
    private static void check(boolean result) {
        if(!result)throw new AssertionError("Review assertion "+(n+1));
        n++;
    }

    public static void main(String[] args) {
        // Keep natural Chinese when Japanese uses apparent negatives for other functions.
        check(!needsRetry("これしかありません。","只有这个。"));
        check(!needsRetry("遅れるかもしれません。","可能会迟到。"));
        check(!needsRetry("今やらなきゃいけない。","现在必须做。"));
        check(!needsRetry("一緒に遊びませんか？","一起玩吗？"));
        check(!needsRetry("うーん。","嗯……"));
        check(!needsRetry("飲まないよ。","不喝。"));
        check(needsRetry("飲まないよ。","喝。"));
        check(accept("飲まないよ。","喝。","不喝。"));
        check(!accept("飲まないよ。","喝。","喝吧。"));
        check(needsRetry("ううん。","嗯。"));
        check(accept("ううん。","嗯。","不。"));
        check(!accept("ううん。","嗯。",""));
        check(needsRetry("やらないって言ってない。","我说不做。"));
        check(!accept("やらないって言ってない。","我说不做。","我没说要做。"));
        check(accept("やらないって言ってない。","我说不做。","我没说不做。"));

        check(!needsRetry("１，２００円です。","1200日元。"));
        check(!needsRetry("温度は２３.５度。","气温是23.5度。"));
        check(needsRetry("値段は３００円。","价格是1300日元。"));
        check(accept("値段は３００円。","价格是1300日元。","价格是300日元。"));
        check(needsRetry("３人と３人。","3个人。"));
        check(needsRetry("暗証番号は0048。","密码是48。"));
        check(!accept("3時に出発ですか？","4点出发吗？","3点出发。"));
        check(!accept("３人は行かない。","三个人不去。","3个人会去。"));
        check(!accept("６時に来ないよ。","6点他会来。","他不会来。"));
        check(!accept("１２３円。","100日元。","[日] 123円。"));

        check(needsRetry("拝見してもよろしいですか？","可以请您看一下吗？"));
        check(accept("拝見してもよろしいですか？","可以请您看一下吗？","我可以看一下吗？"));
        check(!accept("拝見してもよろしいですか？","可以请您看一下吗？","麻烦您看一下吗？"));
        check(!needsRetry("伺ってもよろしいですか。","我能问一下吗？"));
        check(!needsRetry("お調べいただけますか。","请您查一下好吗？"));
        check(input("聞いてこれが最後だ").equals("聞いて、これが最後だ"));
        check(input("待って、まだ早い").equals("待って、まだ早い"));
        check(input("聞いてみた。").equals("聞いてみた。"));
        check(!accept("聞いてこれが最後だ","听说这是最后一次。","那是最后一次。"));
        check(!needsRetry("",""));
        System.out.println("Review checks passed: "+n);
    }
}
