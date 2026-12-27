// @vitest-environment happy-dom
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { BirthdayField } from "./BirthdayField";

const saved = () => document.querySelector<HTMLInputElement>('input[name="dob"]')!.value;
const open = () => fireEvent.click(document.querySelector<HTMLButtonElement>(".birthday-field > button")!);

describe("date of birth", () => {
  afterEach(cleanup);

  it.each(["1925-06-15", "1990-02-28"])("keeps %s when Done is pressed without a change", (birthday) => {
    render(<BirthdayField defaultValue={birthday} />);
    open();
    fireEvent.click(screen.getByRole("button", { name: "Done" }));
    expect(saved()).toBe(birthday);
  });

  it("starts empty and can be cleared again", () => {
    render(<BirthdayField defaultValue="1990-02-28" />);
    fireEvent.click(screen.getByRole("button", { name: "Clear date of birth" }));
    expect(saved()).toBe("");
  });
});
