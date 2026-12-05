package kotorossa;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public final class Main {
    public static void main(String[] args) throws Exception {
        Config config = Config.load();
        try (Store store = Store.open(config)) {
            TelegramApi api = new TelegramApi(config.token());
            api.setCommands();
            Handler handler = new Handler(store, api, config.allowedUserIds());
            log.info("Бот запущен. Разрешённых пользователей: {}", config.allowedUserIds().size());
            new Poller(api, handler).loop();
        }
    }
}
