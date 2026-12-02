package kotorossa;

public final class Poller {

    private final TelegramApi api;

    private final Handler handler;

    public Poller(TelegramApi api, Handler handler) {
        this.api = api;
        this.handler = handler;
    }

    public void loop() throws InterruptedException {
        long offset = 0;
        while (!Thread.currentThread().isInterrupted()) {
            try {
                for (TelegramApi.Incoming update : api.getUpdates(offset)) {
                    offset = update.updateId() + 1;
                    Reply reply = update.text() == null
                            ? Reply.text("Пришлите текст.")
                            : handler.onText(update.userId(), update.text());
                    sendWithRetry(update.chatId(), reply);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                System.err.println("Сбой опроса Telegram: " + e.getMessage());
                Thread.sleep(3000);
            }
        }
    }

    private void sendWithRetry(long chatId, Reply reply) throws InterruptedException {
        Exception last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                api.send(chatId, reply);
                return;
            } catch (InterruptedException e) {
                throw e;
            } catch (Exception e) {
                last = e;
                Thread.sleep(1000L * attempt);
            }
        }
        System.err.println("Не удалось отправить ответ: " + (last == null ? "" : last.getMessage()));
    }
}
