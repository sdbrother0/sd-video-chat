package com.sdvideochat.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Красивые ссылки вида /room/{id} отдают одну и ту же страницу комнаты.
 */
@Controller
public class PageController {

	@GetMapping("/room/{id}")
	public String room() {
		return "forward:/room.html";
	}

}
