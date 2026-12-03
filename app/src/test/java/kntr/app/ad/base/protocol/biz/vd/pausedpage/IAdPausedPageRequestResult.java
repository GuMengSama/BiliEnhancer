package kntr.app.ad.base.protocol.biz.vd.pausedpage;

public interface IAdPausedPageRequestResult {
    enum ResultType {
        AD("ad"),
        STOCK("stock"),
        NO_AD("no_ad"),
        ERROR("error");

        private final String value;

        ResultType(String value) {
            this.value = value;
        }

        public final String getValue() {
            return value;
        }
    }

    IAdPausedPageData getData();

    String getErrorCode();

    String getFailedReason();

    String getFailedType();

    ResultType getResultType();

    String getStage();
}
