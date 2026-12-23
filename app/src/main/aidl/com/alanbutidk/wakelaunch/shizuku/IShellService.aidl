package com.alanbutidk.wakelaunch.shizuku;

interface IShellService {
    // Transaction code Shizuku reserves for tearing a user service down.
    void destroy() = 16777114;

    // Returns an empty string on success, otherwise the error text.
    String startListening(int userId) = 1;
}
