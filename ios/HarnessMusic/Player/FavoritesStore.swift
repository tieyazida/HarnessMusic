import Foundation

/// 收藏用 UserDefaults 存，够轻量。
final class FavoritesStore: ObservableObject {
    static let shared = FavoritesStore()

    @Published private(set) var songs: [Song] = []
    private let key = "harnessmusic.favorites"

    private init() { load() }

    func contains(_ song: Song) -> Bool {
        songs.contains { $0.id == song.id }
    }

    func toggle(_ song: Song) {
        if let i = songs.firstIndex(where: { $0.id == song.id }) {
            songs.remove(at: i)
        } else {
            songs.insert(song, at: 0)
        }
        save()
    }

    private func load() {
        guard let data = UserDefaults.standard.data(forKey: key),
              let list = try? JSONDecoder().decode([Song].self, from: data) else { return }
        songs = list
    }

    private func save() {
        guard let data = try? JSONEncoder().encode(songs) else { return }
        UserDefaults.standard.set(data, forKey: key)
    }
}
