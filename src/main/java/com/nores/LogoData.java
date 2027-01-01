package com.nores;

import javafx.scene.image.Image;
import java.io.ByteArrayInputStream;
import java.util.Base64;

public final class LogoData {
    private static final String B64 = "iVBORw0KGgoAAAANSUhEUgAAAEAAAAA/CAYAAABQHc7KAAABwUlEQVR4Xu2YwW3DMBAE/Up16cCPACkg7aQSl+EiDLgPBfc4QxiTIiWaJ8rZBfYh8da8HRgw4NNJkpr08XuZRjF36yq/9Ps+DeNQEHbR1/X+tMTeDgHg5UcEYO4OQQAEYFwA3cubRgUQ9itQA8CXiTT37Ca7bAlA6DJ7SAAEQAAEgKUFIAHg83yZ3PyMGrXmu6kGgC19/rk9vLZEa76rBGADgLUlmF+T7a6tANYUYb42F6IWALVlmK/JhEkAGgHUFGK+NB+qVwAolWJ+aTZcrwLgxWyeZj435+aOXVUCYGYBL8F3/r6UT83MHQpiCwAvwPc8L+WXfAgAqTOep2Z4nnMIhFYAqXPO8Jz5nA8NYD7Hc+ZzDgFgsotyf4jUFuDMfDb1jvmUQwEsfRNYIleAcznn8nQYAJeDoFnMnjmTm03Z8yxMhwPIiaXsmTNzcZ72fAnCYQGYmEnlBeCdAZiYY/7tAZiY/XcATLn8YQCYbGk3z2qUyh8KQA8JgAAIwFNpARAAARCAXQHYpVFmYdpmuF831S4V6XAAXGBvhwEYsbxZAAQgCIBpRAjhAEaCEFp+rhFA+A7cLVS+xB7mLpIkVekPePuQjxO9y2UAAAAASUVORK5CYII=";
    public static Image get() {
        if (B64.isEmpty()) return null;
        return new Image(new ByteArrayInputStream(Base64.getDecoder().decode(B64)));
    }
}
