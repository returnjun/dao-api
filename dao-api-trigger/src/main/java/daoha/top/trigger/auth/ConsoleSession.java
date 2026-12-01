package daoha.top.trigger.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

public enum ConsoleSession {
    ADMIN, GUEST;

    private static final String ATTRIBUTE = ConsoleSession.class.getName();

    public static ConsoleSession role(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        return session != null && session.getAttribute(ATTRIBUTE) instanceof ConsoleSession role ? role : null;
    }

    public void start(HttpServletRequest request) {
        clear(request);
        request.getSession(true).setAttribute(ATTRIBUTE, this);
    }

    public static void clear(HttpServletRequest request) {
        HttpSession previous = request.getSession(false);
        if (previous != null) previous.invalidate();
    }
}
