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
        // Clause-final command and clause-internal negation must be checked independently.
        check(needsRetry("急いでいないけど、先に行くなよ。","我不着急，你先去吧。"));
        check(!accept("急いでいないけど、先に行くなよ。","我不着急，你先去吧。","我不着急，你先走。"));
        check(accept("急いでいないけど、先に行くなよ。","我不着急，你先去吧。","我不着急，但你别先走。"));
        check(!needsRetry("窓を開けるな。","不要打开窗户。"));
        check(!needsRetry("早く寝たいな。","真想早点睡。"));
        check(!needsRetry("雨が降るな。","要下雨了。"));
        check(!needsRetry("いい匂いがするな。","真香啊。"));
        check(!needsRetry("最近はよく見るな。","最近经常看到啊。"));
        check(needsRetry("そんな話をするな。","这事特别值得说。"));
        check(!accept("そんな話をするな。","这事特别值得说。","这事特别值得说一下。"));
        check(needsRetry("あれって何?","这是那个。"));
        check(accept("あれって何?","这是那个。","那是什么？"));
        check(!accept("あれって何?","这是那个。","就那样。"));
        check(!needsRetry("あれって何？","那是什么？"));
        check(spoken("あの人に、あの、伝えて。").equals("あの人に、伝えて。"));
        check(spoken("えっと、あの、待って。").equals("待って。"));
        check(spoken("君に、こう、お願いして、こう、頼んだ。").equals("君に、お願いして、頼んだ。"));
        check(spoken("手を、こう、こう、押す。").equals("手を、こう、こう、押す。"));
        check(spoken("こう、折るんだよ。").equals("こう、折るんだよ。"));
        check(spoken("え、弟とってこと？").equals("え、弟と一緒ってこと？"));
        check(spoken("荷物をとってこと？").equals("荷物をとってこと？"));
        check(spoken("一人ってこと?").equals("一人ってこと?"));
        check(NativeMt.English.lostNegative("I didn't see it.","我看到了。"));
        check(!NativeMt.English.lostNegative("I didn't see it.","我没看到。"));
        check(!NativeMt.English.lostNegative("I can't wait to go!","我迫不及待想去！"));
        check(NativeMt.English.lostNegative("He’ll never make it.","他会赶到的。"));
        check(!NativeMt.English.lostNegative("Why don't we go?","我们去吧？"));
        check(!NativeMt.English.lostNegative("Not only that.","而且。"));
        check(NativeMt.English.untranslated("I can see it.","I can see it."));
        check(!NativeMt.English.untranslated("I can see it.","我看得见。"));
        check(!NativeMt.English.untranslated("New York","New York"));
        check(NativeMt.English.cut("Come back. Take care.")==10);
        check(NativeMt.English.cut("Read the blue book")==9);
        System.out.println("Review checks passed: "+n);
    }
}
