import SwiftUI

struct HomeView: View {
    @EnvironmentObject private var playback: PlaybackManager
    @State private var keyword = ""
    @State private var results: [Song] = []
    @State private var loading = false
    @State private var errorText: String?

    var body: some View {
        NavigationStack {
            ZStack {
                Theme.background.ignoresSafeArea()

                VStack(spacing: 0) {
                    searchField

                    if loading {
                        Spacer()
                        ProgressView().tint(Theme.red)
                        Spacer()
                    } else if let errorText {
                        Spacer()
                        VStack(spacing: 10) {
                            Image(systemName: "wifi.exclamationmark").font(.largeTitle)
                            Text(errorText).font(.footnote)
                        }
                        .foregroundStyle(Theme.secondaryText)
                        Spacer()
                    } else if results.isEmpty {
                        Spacer()
                        VStack(spacing: 10) {
                            Image(systemName: "music.note.list").font(.largeTitle)
                            Text("搜索歌曲、歌手或专辑").font(.footnote)
                        }
                        .foregroundStyle(Theme.secondaryText)
                        Spacer()
                    } else {
                        List(results) { song in
                            SongRow(song: song)
                                .listRowBackground(Theme.background)
                                .contentShape(Rectangle())
                                .onTapGesture { playback.play(song, in: results) }
                        }
                        .listStyle(.plain)
                        .scrollContentBackground(.hidden)
                    }
                }
            }
            .navigationTitle("HarnessMusic")
            .navigationBarTitleDisplayMode(.inline)
        }
    }

    private var searchField: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass").foregroundStyle(Theme.secondaryText)
            TextField("搜索歌曲", text: $keyword)
                .submitLabel(.search)
                .onSubmit { Task { await search() } }
                .autocorrectionDisabled()
            if !keyword.isEmpty {
                Button {
                    keyword = ""
                    results = []
                } label: {
                    Image(systemName: "xmark.circle.fill").foregroundStyle(Theme.secondaryText)
                }
            }
        }
        .padding(.horizontal, 14)
        .frame(height: 42)
        .background(Theme.card, in: Capsule())
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
    }

    private func search() async {
        let q = keyword.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return }
        loading = true
        errorText = nil
        do {
            results = try await NeteaseAPI.shared.search(keyword: q)
        } catch {
            errorText = error.localizedDescription
            results = []
        }
        loading = false
    }
}

struct SongRow: View {
    let song: Song
    @EnvironmentObject private var favorites: FavoritesStore

    var body: some View {
        HStack(spacing: 12) {
            AsyncImage(url: song.picURL) { phase in
                if let image = phase.image {
                    image.resizable().aspectRatio(contentMode: .fill)
                } else {
                    Rectangle().fill(Theme.card)
                        .overlay(Image(systemName: "music.note").foregroundStyle(Theme.secondaryText))
                }
            }
            .frame(width: 46, height: 46)
            .clipShape(RoundedRectangle(cornerRadius: 8))

            VStack(alignment: .leading, spacing: 3) {
                Text(song.name).font(.system(size: 15)).lineLimit(1)
                Text(song.artist).font(.system(size: 12)).foregroundStyle(Theme.secondaryText).lineLimit(1)
            }
            Spacer()
            Text(song.durationText).font(.system(size: 12)).foregroundStyle(Theme.secondaryText)
            Button {
                favorites.toggle(song)
            } label: {
                Image(systemName: favorites.contains(song) ? "heart.fill" : "heart")
                    .foregroundStyle(favorites.contains(song) ? Theme.red : Theme.secondaryText)
            }
            .buttonStyle(.plain)
        }
        .padding(.vertical, 4)
    }
}
