import Foundation

/// Which library a request works on: the family's, or the signed-in person's own (ioPix's Family / Mine switch).
///
/// The choice on screen is the iPhone and iPad app's alone: it is kept in the app's own settings, which the share
/// sheet, the widgets and the Apple TV app do not read, so those keep to the family's library. A request says "mine"
/// with the header X-Library (IopixClient.request); without it the server answers from the family's library.
enum LibraryChoice {
    private static let key = "iopix.library.mine"

    /// The library the app shows.
    static var mine: Bool {
        get { UserDefaults.standard.bool(forKey: key) }
        set { UserDefaults.standard.set(newValue, forKey: key) }
    }

    /// For the work inside `withValue`: this library whatever the app shows. true: the person's own (an upload sent
    /// there); false: the family's (the Mac's desktop pictures, the widget's photos, Spotlight); nil: the one on screen.
    @TaskLocal static var forced: Bool?

    /// Whether a request made now is for the person's own library.
    static var asksForMine: Bool { forced ?? mine }
}
