import SwiftUI

@main
struct HarnessMusicApp: App {
    @StateObject private var playback = PlaybackManager.shared

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(playback)
                .environmentObject(FavoritesStore.shared)
                .preferredColorScheme(.dark)
        }
    }
}
