package kotorossa;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public final class Poller {
    private final TelegramApi api;
    private final Handler handler;

    public Poller(TelegramApi api, Handler handler) { this.api = api; this.handler = handler; }

    public void loop() throws InterruptedException {
        long offset = 0;
        while (!Thread.currentThread().isInterrupted()) {
            try {
                for (TelegramApi.Incoming update : api.getUpdates(offset)) {
                    offset = update.updateId() + 1;
                    try { handler.handle(update); }
                    catch (InterruptedException e) { throw e; }
                    catch (Exception e) { log.error("Не удалось обработать update {}", update.updateId(), e); }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                log.error("Ошибка опроса Telegram", e);
                Thread.sleep(3000);
            }
        }
    }
}
