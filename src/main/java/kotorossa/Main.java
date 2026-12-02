package kotorossa;

public final class Main {

    public static void main(String[] args) throws Exception {
        Config config = Config.load();
        try (Store store = Store.open(config.database())) {
            Handler handler = new Handler(store, config.allowedUserIds());
            TelegramApi api = new TelegramApi(config.token());
            System.out.println("Бот запущен. Доступ есть у " + config.allowedUserIds().size() + " человек.");
            new Poller(api, handler).loop();
        }
    }
}
