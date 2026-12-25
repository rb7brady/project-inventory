package discinventory.access;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Tells other parts of the app who is signed in. */
@Component
public class CurrentUser {

  /** The owner's name, as Google gives it. */
  public String name() {
    Authentication signedIn = SecurityContextHolder.getContext().getAuthentication();
    if (signedIn != null && signedIn.getPrincipal() instanceof SignIn signIn) {
      return signIn.name();
    }
    throw new IllegalStateException("Nobody is signed in.");
  }
}
