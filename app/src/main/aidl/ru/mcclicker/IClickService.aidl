package ru.mcclicker;

interface IClickService {
    // destroy() зарезервирован Shizuku: transaction id 16777114 (так же в официальном demo).
    // Без него сервер Shizuku не сможет корректно остановить UserService.
    void destroy() = 16777114;

    // keyCode — android.view.KeyEvent.KEYCODE_*, holdMs — длительность нажатия.
    void pressKey(int keyCode, int holdMs) = 1;
    boolean isReady() = 2;
    String lastError() = 3;
}
