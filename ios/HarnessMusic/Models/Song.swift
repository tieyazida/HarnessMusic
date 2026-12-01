import Foundation

/// 一首歌的最小信息集合，够播放页与列表展示用。
struct Song: Identifiable, Hashable, Codable {
    let id: Int
    var name: String
    var artist: String
    var album: String
    var picURL: URL?
    var durationMS: Int

    var durationText: String {
        let total = durationMS / 1000
        return String(format: "%d:%02d", total / 60, total % 60)
    }

    /// 网易云外链，AVPlayer 会自动跟随 302 跳转。
    var streamURL: URL? {
        URL(string: "https://music.163.com/song/media/outer/url?id=\(id).mp3")
    }
}

struct LyricLine: Identifiable, Hashable {
    let id = UUID()
    let time: TimeInterval
    let text: String
}
