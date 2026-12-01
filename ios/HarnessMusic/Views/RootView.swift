import SwiftUI

struct RootView: View {
    @EnvironmentObject private var playback: PlaybackManager

    var body: some View {
        ZStack(alignment: .bottom) {
            TabView {
                HomeView()
                    .tabItem { Label("发现", systemImage: "magnifyingglass") }
                FavoritesView()
                    .tabItem { Label("收藏", systemImage: "heart") }
                QueueView()
                    .tabItem { Label("播放队列", systemImage: "list.bullet") }
            }
            .tint(Theme.red)

            if playback.current != nil {
                MiniPlayerBar()
                    .padding(.horizontal, 12)
                    .padding(.bottom, 52)
            }
        }
        .sheet(isPresented: $playback.showPlayer) {
            PlayerView()
        }
    }
}

enum Theme {
    static let red = Color(red: 0.925, green: 0.255, blue: 0.255)
    static let background = Color(red: 0.07, green: 0.07, blue: 0.08)
    static let card = Color(red: 0.12, green: 0.12, blue: 0.13)
    static let secondaryText = Color.white.opacity(0.55)
}
