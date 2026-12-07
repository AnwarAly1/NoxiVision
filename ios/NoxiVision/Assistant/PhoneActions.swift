import Contacts
import Foundation
import MediaPlayer
import MessageUI
import NoxiCore
import UIKit
import UserNotifications

/**
 * The iPhone's own abilities for the assistant's tools (Android `AndroidPhoneActions`): Contacts, a
 * call through `tel:`, a text in the Messages composer, reminders as local notifications, and the
 * Music app's player. iOS lets an app place a call or show the composer only while it is on screen,
 * and asks once more itself before each call; the user sends each text from the composer. WhatsApp
 * through its `whatsapp://send` link: the chat opens with the message written, and the user sends it.
 */
@MainActor
final class PhoneActions: NSObject, MFMessageComposeViewControllerDelegate {
    private var composing: CheckedContinuation<MessageComposeResult, Never>?

    /** Contacts whose name matches `query`, at most `limit`. Needs Contacts access. */
    func findContacts(_ query: String, limit: Int = 5) async -> [Contact] {
        await Task.detached(priority: .userInitiated) {
            Self.contacts(matching: CNContact.predicateForContacts(matchingName: query), limit: limit)
        }.value
    }

    /** The contact a number belongs to, so they are named rather than read out; nil when none. */
    func contactForNumber(_ number: String) async -> Contact? {
        await Task.detached(priority: .userInitiated) {
            Self.contacts(matching: CNContact.predicateForContacts(matching: CNPhoneNumber(stringValue: number)), limit: 1).first
        }.value
    }

    /** The contacts the predicate finds, with their numbers and addresses. */
    nonisolated private static func contacts(matching predicate: NSPredicate, limit: Int) -> [Contact] {
        let keys: [CNKeyDescriptor] = [
            CNContactFormatter.descriptorForRequiredKeys(for: .fullName),
            CNContactPhoneNumbersKey as CNKeyDescriptor,
            CNContactEmailAddressesKey as CNKeyDescriptor,
        ]
        let found = (try? CNContactStore().unifiedContacts(matching: predicate, keysToFetch: keys)) ?? []
        return found.prefix(limit).compactMap { contact -> Contact? in
            guard let name = CNContactFormatter.string(from: contact, style: .fullName), !name.isEmpty else { return nil }
            let phones = contact.phoneNumbers.map { ContactPhone($0.value.stringValue, label($0.label)) }
            let emails = contact.emailAddresses.map { $0.value as String }
            return Contact(name: name, phones: phones, emails: emails)
        }
    }

    /** "mobile" for the number to call or text, as Android's labels say it. */
    nonisolated private static func label(_ label: String?) -> String {
        switch label {
        case CNLabelPhoneNumberMobile?, CNLabelPhoneNumberiPhone?: return "mobile"
        case CNLabelHome?: return "home"
        case CNLabelWork?: return "work"
        case CNLabelPhoneNumberMain?: return "main"
        default: return "other"
        }
    }

    /** Opens the call; iOS shows its own "Call …?" before it dials. Only with the app on screen. */
    func call(_ number: String) async -> ActionOutcome {
        guard UIApplication.shared.applicationState == .active else {
            return ActionOutcome(false, "The iPhone places calls only with Noxi Vision open. Ask the user to open it and ask again.")
        }
        guard let url = URL(string: "tel:" + number) else { return ActionOutcome(false, "That is not a number the iPhone can call.") }
        let opened = await UIApplication.shared.open(url)
        return opened
            ? ActionOutcome(true, "Calling \(number) now (iOS asks the user once more before it dials).")
            : ActionOutcome(false, "The iPhone refused to place the call.")
    }

    /** The Messages composer, filled in; the user sends it. Only with the app on screen. */
    func sendText(_ number: String, message: String) async -> ActionOutcome {
        guard MFMessageComposeViewController.canSendText() else {
            return ActionOutcome(false, "This iPhone cannot send texts.")
        }
        guard UIApplication.shared.applicationState == .active, let host = Self.topViewController() else {
            return ActionOutcome(false, "The iPhone sends texts only with Noxi Vision open. Ask the user to open it and ask again.")
        }
        composing?.resume(returning: .cancelled)
        let composer = MFMessageComposeViewController()
        composer.recipients = [number]
        composer.body = message
        composer.messageComposeDelegate = self
        let result = await withCheckedContinuation { (continuation: CheckedContinuation<MessageComposeResult, Never>) in
            composing = continuation
            host.present(composer, animated: true)
        }
        switch result {
        case .sent: return ActionOutcome(true, "Text sent to \(number).")
        case .cancelled: return ActionOutcome(false, "declined: the user did not send it")
        default: return ActionOutcome(false, "The iPhone could not send the text.")
        }
    }

    /** Why WhatsApp's chat with `number` cannot open now, or nil when it can. */
    func whatsAppProblem(_ number: String) -> ActionOutcome? {
        guard let url = URL(string: "whatsapp://"), UIApplication.shared.canOpenURL(url) else {
            return ActionOutcome(false, "WhatsApp is not installed on the iPhone.")
        }
        guard Self.international(number) != nil else {
            return ActionOutcome(
                false,
                "On iPhone, WhatsApp needs the number with its country code (+212…), and this one has none. A text works (via phone)."
            )
        }
        guard UIApplication.shared.applicationState == .active else {
            return ActionOutcome(false, "The iPhone opens WhatsApp only with Noxi Vision open. Ask the user to open it and ask again.")
        }
        return nil
    }

    /** WhatsApp's chat with `number`, `message` written in its box and not sent: the user sends it. */
    func writeOnWhatsApp(_ number: String, message: String, who: String) async -> ActionOutcome {
        if let problem = whatsAppProblem(number) { return problem }
        guard let digits = Self.international(number),
              let text = message.addingPercentEncoding(withAllowedCharacters: Self.unreserved),
              let url = URL(string: "whatsapp://send?phone=\(digits)&text=\(text)")
        else { return ActionOutcome(false, "The iPhone could not open WhatsApp's chat.") }
        guard await UIApplication.shared.open(url) else { return ActionOutcome(false, "The iPhone could not open WhatsApp's chat.") }
        return ActionOutcome(
            true,
            "WhatsApp is open on the chat with \(who), the message written in its box but not sent: on iPhone the user taps Send in WhatsApp themselves."
        )
    }

    /** The number with its country code, digits only, as WhatsApp's links take it; nil without one. */
    nonisolated static func international(_ number: String) -> String? {
        let trimmed = number.trimmingCharacters(in: .whitespacesAndNewlines)
        let digits = trimmed.filter { $0.isASCII && $0.isNumber }
        if trimmed.hasPrefix("+") { return digits.isEmpty ? nil : digits }
        if trimmed.hasPrefix("00"), digits.count > 2 { return String(digits.dropFirst(2)) }
        return nil
    }

    /** Characters a link's query value keeps as they are (RFC 3986 unreserved). */
    private static let unreserved = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~")

    nonisolated func messageComposeViewController(_ controller: MFMessageComposeViewController, didFinishWith result: MessageComposeResult) {
        Task { @MainActor in
            controller.dismiss(animated: true)
            self.composing?.resume(returning: result)
            self.composing = nil
        }
    }

    /** A local notification with a sound at `atMs`; iOS keeps it across a restart. */
    func setReminder(atMs: Int64, text: String) async -> ActionOutcome {
        let content = UNMutableNotificationContent()
        content.title = AssistantStrings.reminderTitle
        content.body = text
        content.sound = .default
        let date = Date(timeIntervalSince1970: TimeInterval(atMs) / 1_000)
        let parts = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute, .second], from: date)
        let request = UNNotificationRequest(
            identifier: "reminder-\(atMs)-\(abs(text.hashValue))",
            content: content,
            trigger: UNCalendarNotificationTrigger(dateMatching: parts, repeats: false)
        )
        do {
            try await UNUserNotificationCenter.current().add(request)
            return ActionOutcome(true, "set")
        } catch {
            return ActionOutcome(false, "The iPhone could not set the reminder.")
        }
    }

    /** The Music app's player; iOS gives apps no media keys for other players. */
    func media(_ command: MediaCommand) -> ActionOutcome {
        let player = MPMusicPlayerController.systemMusicPlayer
        let done: String
        switch command {
        case .play:
            player.play()
            done = "Playing."
        case .pause:
            player.pause()
            done = "Paused."
        case .next:
            player.skipToNextItem()
            done = "Skipped to the next track."
        case .previous:
            player.skipToPreviousItem()
            done = "Back to the previous track."
        }
        return ActionOutcome(true, "\(done) (On iPhone this controls the Music app only.)")
    }

    /** The screen the composer goes over: the app's top view controller. */
    private static func topViewController() -> UIViewController? {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first { $0.activationState == .foregroundActive }
        var top = scene?.windows.first { $0.isKeyWindow }?.rootViewController
        while let presented = top?.presentedViewController { top = presented }
        return top
    }
}
