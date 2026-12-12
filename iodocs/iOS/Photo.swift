import SwiftUI
import UIKit
import VisionKit

/// The server's pictures, asked with the app password and kept in memory while the app runs (never on disk).
actor PhotoStore {
    static let shared = PhotoStore()

    private let memory = NSCache<NSString, UIImage>()
    private var running: [String: Task<UIImage?, Never>] = [:]

    func image(_ path: String, small: Bool, credential: DeviceCredential) async -> UIImage? {
        let key = path + (small ? "?size=small" : "")
        if let got = memory.object(forKey: key as NSString) { return got }
        if let task = running[key] { return await task.value }
        let task = Task<UIImage?, Never> {
            var req = URLRequest(url: DeviceSignIn.url(credential.base, key))
            credential.authorize(&req)
            guard let (data, resp) = try? await API.session.data(for: req), (resp as? HTTPURLResponse)?.statusCode == 200,
                  let img = UIImage(data: data) else { return nil }
            return img
        }
        running[key] = task
        let img = await task.value
        running[key] = nil
        if let img { memory.setObject(img, forKey: key as NSString) }
        return img
    }

    func forget() { memory.removeAllObjects() }
}

/// One of the server's pictures, filling the frame it is given; `symbol` stands in while there is none.
struct PhotoView: View {
    @EnvironmentObject private var model: AppModel
    let path: String?
    var small = false
    var fit = false
    var symbol = "photo"

    @State private var image: UIImage?

    var body: some View {
        ZStack {
            if let image {
                Image(uiImage: image).resizable().aspectRatio(contentMode: fit ? .fit : .fill)
            } else {
                Rectangle().fill(Color(.secondarySystemFill))
                Image(systemName: symbol).font(small ? .body : .title).foregroundStyle(.secondary)
            }
        }
        .task(id: path) {
            image = nil
            guard let path, let c = model.credential else { return }
            image = await PhotoStore.shared.image(path, small: small, credential: c)
        }
    }
}

extension UIImage {
    /// A JPEG to send: upright, at most `side` pixels on its longest side.
    func jpeg(side: CGFloat = 3000, quality: CGFloat = 0.88) -> Data? {
        let longest = max(size.width, size.height) * scale
        let ratio = min(1, side / max(longest, 1))
        let target = CGSize(width: (size.width * scale * ratio).rounded(), height: (size.height * scale * ratio).rounded())
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        return UIGraphicsImageRenderer(size: target, format: format).image { _ in
            UIColor.white.setFill()
            UIRectFill(CGRect(origin: .zero, size: target))
            draw(in: CGRect(origin: .zero, size: target))
        }.jpegData(compressionQuality: quality)
    }
}

/// The camera, where the device has one.
struct CameraPicker: UIViewControllerRepresentable {
    static var available: Bool { UIImagePickerController.isSourceTypeAvailable(.camera) }
    let onImage: (UIImage) -> Void
    @Environment(\.dismiss) private var dismiss

    func makeUIViewController(context: Context) -> UIImagePickerController {
        let picker = UIImagePickerController()
        picker.sourceType = .camera
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ controller: UIImagePickerController, context: Context) {}

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    final class Coordinator: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate {
        let parent: CameraPicker
        init(_ parent: CameraPicker) { self.parent = parent }

        func imagePickerController(_ picker: UIImagePickerController, didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) {
            if let image = info[.originalImage] as? UIImage { parent.onImage(image) }
            parent.dismiss()
        }

        func imagePickerControllerDidCancel(_ picker: UIImagePickerController) { parent.dismiss() }
    }
}

/// The document camera: finds the page's edges, straightens it, one or more pages.
struct DocumentScanner: UIViewControllerRepresentable {
    static var available: Bool { VNDocumentCameraViewController.isSupported }
    let onPages: ([UIImage]) -> Void
    @Environment(\.dismiss) private var dismiss

    func makeUIViewController(context: Context) -> VNDocumentCameraViewController {
        let scanner = VNDocumentCameraViewController()
        scanner.delegate = context.coordinator
        return scanner
    }

    func updateUIViewController(_ controller: VNDocumentCameraViewController, context: Context) {}

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    final class Coordinator: NSObject, VNDocumentCameraViewControllerDelegate {
        let parent: DocumentScanner
        init(_ parent: DocumentScanner) { self.parent = parent }

        func documentCameraViewController(_ controller: VNDocumentCameraViewController, didFinishWith scan: VNDocumentCameraScan) {
            parent.onPages((0..<scan.pageCount).map { scan.imageOfPage(at: $0) })
            parent.dismiss()
        }

        func documentCameraViewControllerDidCancel(_ controller: VNDocumentCameraViewController) { parent.dismiss() }

        func documentCameraViewController(_ controller: VNDocumentCameraViewController, didFailWithError error: Error) { parent.dismiss() }
    }
}

/// A file of the server's, written where Quick Look can show it, for as long as it is looked at: the folder is emptied
/// when the app starts and when it signs out.
enum OpenedFiles {
    static let folder = FileManager.default.temporaryDirectory.appendingPathComponent("opened", isDirectory: true)

    static func write(_ data: Data, id: Int, name: String) throws -> URL {
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let file = folder.appendingPathComponent("\(id)-" + name.replacingOccurrences(of: "/", with: "-"))
        try data.write(to: file, options: [.atomic, .completeFileProtection])
        return file
    }

    static func clear() { try? FileManager.default.removeItem(at: folder) }
}

/// A person of the family, as their initials in their colour.
struct PersonBadge: View {
    let person: Person
    var size: CGFloat = 26

    var body: some View {
        Text(person.initials ?? String(person.displayName.prefix(1)))
            .font(.system(size: size * 0.42, weight: .semibold))
            .foregroundStyle(.white)
            .frame(width: size, height: size)
            .background(Circle().fill(Color(hex: person.color) ?? .gray))
            .accessibilityLabel(person.displayName)
    }
}
