import SwiftUI

struct FavoritesView: View {
    @EnvironmentObject private var playback: PlaybackManager
    @EnvironmentObject private var favorites: FavoritesStore

    var body: some View {
        NavigationStack {
            ZStack {
                Theme.background.ignoresSafeArea()
                if favorites.songs.isEmpty {
                    VStack(spacing: 10) {
                        Image(systemName: "heart").font(.largeTitle)
                        Text("还没有收藏的歌曲").font(.footnote)
                    }
                    .foregroundStyle(Theme.secondaryText)
                } else {
                    List(favorites.songs) { song in
                        SongRow(song: song)
                            .listRowBackground(Theme.background)
                            .contentShape(Rectangle())
                            .onTapGesture { playback.play(song, in: favorites.songs) }
                    }
                    .listStyle(.plain)
                    .scrollContentBackground(.hidden)
                }
            }
            .navigationTitle("我的收藏")
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}
