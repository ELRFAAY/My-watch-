package nodomain.freeyourgadget.gadgetbridge.internet.data

/**
 * Whether Gadgetbridge can go online: by itself (direct internet access), or through the Internet Helper.
 */
interface InternetAccessRepository {
    /** Whether Gadgetbridge may go online itself, without the Internet Helper. */
    fun hasDirectAccess(): Boolean

    /** Whether Gadgetbridge has direct access, or the Internet Helper is bound. Starts binding it if it isn't. */
    fun hasAccess(): Boolean
}
