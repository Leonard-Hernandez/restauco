package com.lsoftware.restauco.usecase.menu.dto;

import com.lsoftware.restauco.entity.menu.model.Dish;

/** A dish on the published menu, with its category name and whether it can be sold right now. */
public record Product(Dish dish, String category) {

    public boolean available() {
        return dish.orderable();
    }
}
