package com.cardarena.server.wallet;

import com.cardarena.server.auth.AuthUser;
import com.cardarena.server.wallet.WalletDtos.WalletView;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/wallet")
public class WalletController {

  private final WalletService wallet;

  public WalletController(WalletService wallet) {
    this.wallet = wallet;
  }

  /** The caller's balance and their most recent chip movements. */
  @GetMapping
  public WalletView wallet(@AuthenticationPrincipal Jwt jwt) {
    return wallet.view(AuthUser.from(jwt).id());
  }

  /** Claims today's free chips; 409 if they were already claimed. */
  @PostMapping("/daily-bonus")
  public WalletView claimDailyBonus(@AuthenticationPrincipal Jwt jwt) {
    return wallet.claimDailyBonus(AuthUser.from(jwt).id());
  }
}
