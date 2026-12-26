package com.aminio.iranposttracker;

/**
 * Stable, machine-readable identifiers attached to diagnostic log rows so a developer can grep the
 * exact failure point from a user-exported backup or a screenshot of the logs sheet.
 *
 * <p>Rules: codes are UPPER_SNAKE_CASE, append-only, and never renamed or reused — an old backup
 * must keep decoding to the same meaning. The human-readable "reason" lives in the log title/body;
 * the code is the durable key. Each constant below notes where it is emitted.
 */
final class Codes {
    private Codes() {}

    // --- extra-details ("see more") lookup ---
    static final String DETAILS_OK          = "DETAILS_OK";           // receipt fetched successfully
    static final String DETAILS_HTTP_REJECT = "DETAILS_HTTP_REJECT";  // verify POST >=400 or looked rejected
    static final String DETAILS_HTTP_UNAVAIL= "DETAILS_HTTP_UNAVAIL"; // detail GET >=400
    static final String DETAILS_EMPTY       = "DETAILS_EMPTY";        // parsed receipt carried no readable fields
    static final String DETAILS_NET_FAIL    = "DETAILS_NET_FAIL";     // exception during details fetch

    // --- tracking / search flow ---
    static final String CHECK_START         = "CHECK_START";          // per-parcel check begins (verbose)
    static final String PAGE_LOADED         = "PAGE_LOADED";          // tracking page fetched, scanning
    static final String REJECT_EXPIRED      = "REJECT_EXPIRED";       // postal says older than 6 months
    static final String REJECT_INVALID      = "REJECT_INVALID";       // postal rejected the number
    static final String FORM_NO_CAPTCHA     = "FORM_NO_CAPTCHA";      // search form / captcha img absent
    static final String CAPTCHA_IMG_BAD     = "CAPTCHA_IMG_BAD";      // captcha response was not an image
    static final String CAPTCHA_AUTO_TRY    = "CAPTCHA_AUTO_TRY";     // auto-read code submitted
    static final String CAPTCHA_AUTO_REJECT = "CAPTCHA_AUTO_REJECT";  // auto code not accepted
    static final String CAPTCHA_MANUAL_WAIT = "CAPTCHA_MANUAL_WAIT";  // waiting for a human to type it
    static final String CAPTCHA_TTL_EXPIRE  = "CAPTCHA_TTL_EXPIRE";   // pending captcha timed out
    static final String CHECK_NET_FAIL      = "CHECK_NET_FAIL";       // network/parse exception in check()

    // --- capture success ---
    static final String PHOTO_OK            = "PHOTO_OK";             // courier photo cached / url kept
    static final String EVENTS_OK           = "EVENTS_OK";            // timeline events captured

    // --- backup / restore ---
    static final String BACKUP_EXPORT       = "BACKUP_EXPORT";        // snapshot written to file
    static final String BACKUP_IMPORT       = "BACKUP_IMPORT";        // snapshot applied (replace/merge)

    // --- manual captcha (MainActivity) ---
    static final String MANUAL_SESSION_LOST = "MANUAL_SESSION_LOST";  // captcha session lost on restart
    static final String MANUAL_EXPIRED      = "MANUAL_EXPIRED";       // manual submit -> expired
    static final String MANUAL_INVALID      = "MANUAL_INVALID";       // manual submit -> invalid
    static final String MANUAL_CAPTCHA_REJECT = "MANUAL_CAPTCHA_REJECT"; // manual code not accepted
    static final String MANUAL_SUBMIT_FAIL  = "MANUAL_SUBMIT_FAIL";   // manual submit threw
}
