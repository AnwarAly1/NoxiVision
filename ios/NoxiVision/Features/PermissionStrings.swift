import NoxiCore

/// What each permission's rationale says before iOS asks (Android `app` `res/values/strings.xml`,
/// `permission_*`), with the iOS facts: Apple's speech recognition, Bluetooth rather than Nearby
/// devices, and notifications that start directions found in the background. iOS asks for the local
/// network by itself, so it has no rationale.
enum PermissionStrings {
    static func icon(_ permission: AppPermission) -> NoxiIcon {
        switch permission {
        case .localNetwork: return .lan
        case .camera: return .photoCamera
        case .microphone: return .mic
        case .bluetooth: return .bluetooth
        case .notifications: return .notifications
        case .location: return .nearMe
        case .contacts: return .person
        case .callPhone: return .call
        case .sms: return .sms
        }
    }

    static func title(_ permission: AppPermission) -> String {
        switch permission {
        case .localNetwork: return "Allow local network access"
        case .camera: return "Allow the camera"
        case .microphone: return "Allow the microphone"
        case .bluetooth: return "Allow Bluetooth"
        case .notifications: return "Allow notifications"
        case .location: return "Allow your location"
        case .contacts: return "Allow your contacts"
        case .callPhone: return "Allow phone calls"
        case .sms: return "Allow sending texts"
        }
    }

    static func body(_ permission: AppPermission) -> String {
        switch permission {
        case .localNetwork:
            return "Noxi Vision connects to the Noxi Vision server running on your computer over your Wi-Fi. Without local network access, the connection times out."
        case .camera:
            return "Noxi Vision sends a picture from your back camera with each message, so Claude can see what you see. Pictures go only to the Noxi Vision server on your computer. Without the camera, Claude gets your messages only."
        case .microphone:
            return "Noxi Vision listens only while the mic button is on, or for “Hey Claude” when you turn it on. Apple's speech recognition turns your words into text, on the iPhone when your language is installed there, and the text goes to Claude. Without the microphone you can still type."
        case .bluetooth:
            return "Your Meta glasses connect to the iPhone over Bluetooth. Noxi Vision needs Bluetooth access to reach them and to use their microphone. The phone camera works without it."
        case .notifications:
            return "With Noxi Vision in the background, iOS lets it open nothing, so directions Claude finds then arrive as a notification: tap it and they start. Without notifications, those directions wait until you come back to the app."
        case .location:
            return "While sharing your location is on, each message tells Claude where your iPhone is: the street and the coordinates, and your speed when you move. Claude can then tell you what is around you and find the places you ask for. Your location goes only with your messages, to the Noxi Vision server and Claude. Without it, directions in Maps still work."
        case .contacts:
            return "When you ask Claude to call or text someone by name, the iPhone finds them in your contacts. Only the people Claude looks up go to the Noxi Vision server and Claude, never the whole list."
        // iOS asks before each call and the user sends each text, so these two are never asked for.
        case .callPhone:
            return "Claude can call someone for you. The iPhone always tells you who it will call and waits for your yes, said aloud or tapped, then iOS asks once more before it dials."
        case .sms:
            return "Claude can write a text for you. The iPhone reads you the message and waits for your yes, then opens it in Messages for you to send."
        }
    }
}
