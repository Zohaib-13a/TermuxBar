package com.termuxbar.app.shizuku;

interface ITermuxInjector {
    int runInput(in String[] args) = 1;
    void destroy() = 16777114;
}
