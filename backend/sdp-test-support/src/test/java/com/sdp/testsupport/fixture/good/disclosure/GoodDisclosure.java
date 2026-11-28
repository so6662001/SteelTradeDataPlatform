package com.sdp.testsupport.fixture.good.disclosure;

public final class GoodDisclosure {
    public static boolean canDisclose(int enterprises, int threshold) {
        return enterprises >= threshold;
    }
}
