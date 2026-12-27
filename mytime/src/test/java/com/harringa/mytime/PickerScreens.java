package com.harringa.mytime;

/** The screens the time picker is tried on, as Robolectric's qualifiers. */
final class PickerScreens {

    /** An ordinary phone, held upright. */
    static final String PHONE = "w411dp-h891dp-port-420dpi";

    static final String PHONE_BY_NIGHT = "w411dp-h891dp-port-night-420dpi";

    /** As small as a phone gets. */
    static final String SMALL = "w320dp-h640dp-port-xhdpi";

    /** A small phone on its side, which the dial is too high for. */
    static final String LOW = "w569dp-h290dp-land-xhdpi";

    private PickerScreens() {
    }
}
