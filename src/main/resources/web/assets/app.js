/* PH Semi-Monthly Payroll — the local interface.
 *
 * Every rule and every peso lives in the Java domain behind /api; this file only
 * draws the answers and sends what was typed. All user text goes in with
 * textContent, never as markup. */
(function () {
  "use strict";

  var state = null;      // /api/state
  var payroll = null;    // the open cut-off
  var remittance = null; // the open month
  var selected = null;   // the employee whose entry is being edited
  var editing = null;    // the employee being added or changed
  var lines = { earnings: [], deductions: [] };

  function el(tag, cls, text) {
    var n = document.createElement(tag);
    if (cls) n.className = cls;
    if (text !== undefined && text !== null) n.textContent = String(text);
    return n;
  }
  function byId(id) { return document.getElementById(id); }
  function clear(n) { while (n.firstChild) n.removeChild(n.firstChild); }
  function row(cells, kind) {
    var tr = el("tr");
    if (kind) tr.className = kind;
    cells.forEach(function (c) {
      var head = kind === "head" || kind === "tot";
      var td = el(head ? "th" : "td");
      var value = c;
      if (c && typeof c === "object" && !(c instanceof Node)) {
        if (c.num) td.className = "num";
        value = c.v;
      }
      if (value instanceof Node) td.appendChild(value); else td.textContent = value == null ? "" : String(value);
      tr.appendChild(td);
    });
    return tr;
  }
  function stack(table) {
    table.classList.add("stack");
    Array.prototype.forEach.call(table.rows, function (tr) {
      Array.prototype.forEach.call(tr.cells, function (c, i) {
        c.setAttribute("data-label", table.rows[0].cells[i].textContent);
      });
    });
  }
  function num(v) { return { num: true, v: v }; }
  function button(text, onClick, cls) {
    var b = el("button", cls || "", text);
    b.type = "button";
    b.addEventListener("click", onClick);
    return b;
  }
  function input(value, cls, placeholder) {
    var i = el("input", cls || "");
    i.type = "text";
    i.value = value == null ? "" : value;
    if (placeholder) i.placeholder = placeholder;
    return i;
  }

  function flash(msg, level) {
    var box = byId("flash");
    box.textContent = msg || "";
    if (level) box.setAttribute("data-level", level); else box.removeAttribute("data-level");
    box.hidden = !msg;
    if (msg) window.scrollTo({ top: 0, behavior: "smooth" });
  }

  function api(method, path, body) {
    var opts = { method: method, headers: {} };
    if (body !== undefined) { opts.headers["Content-Type"] = "application/json"; opts.body = JSON.stringify(body); }
    return fetch(path, opts).then(function (r) {
      return r.json().then(function (j) {
        if (!r.ok) throw new Error(j && j.error ? j.error : "the tool returned " + r.status);
        return j;
      });
    });
  }
  function fail(e) { flash(e.message, "bad"); }
  function q(params) {
    return "?" + Object.keys(params).map(function (k) {
      return encodeURIComponent(k) + "=" + encodeURIComponent(params[k]);
    }).join("&");
  }

  /* ---------- tabs ---------- */

  byId("tabs").addEventListener("click", function (ev) {
    var b = ev.target.closest(".tab");
    if (!b) return;
    Array.prototype.forEach.call(document.querySelectorAll(".tab"), function (t) {
      t.classList.toggle("on", t === b);
    });
    ["payroll", "people", "remittance", "rates"].forEach(function (v) {
      byId("view-" + v).hidden = v !== b.getAttribute("data-view");
    });
  });

  /* ---------- state ---------- */

  function loadState() {
    return api("GET", "/api/state").then(function (s) {
      state = s;
      byId("data-file").textContent = s.dataFile;
      byId("rate-file").textContent = s.rateFile;
      drawRateBanner();
      drawTaxBanner();
      drawRateTables();
      drawEmployer();
      drawPeople();
    });
  }

  function drawRateBanner() {
    var b = byId("rate-banner");
    clear(b);
    var r = state.rates;
    if (r.verified) { b.hidden = true; return; }
    b.hidden = false;
    b.appendChild(el("strong", "", "These rate tables have not been checked: " + r.unverified.join(", ") + "."));
    b.appendChild(document.createTextNode(" " + r.verifyNotice
      + " Open the rate file, replace each figure with the one printed on the current circular, then set that"
      + " section's \"verified\" to true and restart. Until then every payslip is stamped DRAFT and no payroll"
      + " can be posted."));
    var code = el("code", "", " " + state.rateFile);
    b.appendChild(code);
  }

  /* The withholding table earlier versions put in the rate file is not the one the BIR prints. */
  function drawTaxBanner() {
    var b = byId("tax-banner");
    clear(b);
    var printed = state.rates.withholding.printedTable;
    b.hidden = !printed;
    if (!printed) return;
    b.appendChild(el("strong", "", "The withholding tax table in your rate file is not the one the BIR prints."));
    b.appendChild(document.createTextNode(" An earlier version of this tool put it there: the yearly table divided by"
      + " 24. The BIR's own semi-monthly table has applied since 1 January 2023 (Revenue Regulations No. 11-2018,"
      + " Annex E). Your table takes up to 7 centavos too much from each taxed person at each cut-off."));
    var table = el("table", "board");
    table.appendChild(row(["Rate", "Your file", "BIR"], "head"));
    state.rates.withholding.table.forEach(function (o, i) {
      if (i) table.appendChild(row([o.ratePercent + "%", o.fixedTax + " on " + o.over,
        printed[i].fixedTax + " on " + printed[i].over]));
    });
    var wrap = el("div", "tablewrap");
    wrap.tabIndex = 0;
    wrap.appendChild(table);
    b.appendChild(wrap);
    var p = el("p", "", "Check the BIR rows against ");
    var a = el("a", "", "Annex E on the BIR site");
    a.href = "https://bir-cdn.bir.gov.ph/local/pdf/Annex%20E%20RR%2011-2018.pdf";
    a.target = "_blank";
    a.rel = "noopener noreferrer";
    p.appendChild(a);
    p.appendChild(document.createTextNode(". The button changes only this table in your rate file. Cut-offs you have"
      + " posted keep their tax. Cut-offs still in draft are worked out again with the BIR table."));
    b.appendChild(p);
    b.appendChild(button("Use the BIR's printed table", function () {
      api("POST", "/api/rates/printed-tax-table", {})
        .then(loadState)
        .then(function () { return payroll ? openPayroll(payroll.period) : null; })
        .then(function () {
          byId("remittance-body").hidden = true;
          flash("Your rate file now has the BIR's printed withholding table.", "ok");
        })
        .catch(fail);
    }, "btn primary"));
  }

  function rateCard(title, prov, pairs) {
    var card = el("div", "rate-card");
    var h = el("h4");
    h.appendChild(document.createTextNode(title + " "));
    h.appendChild(el("span", "chip " + (prov.verified ? "green" : "red"),
      prov.verified ? "checked" : "not checked"));
    card.appendChild(h);
    card.appendChild(el("p", "hint", prov.source));
    if (prov.effective) card.appendChild(el("p", "hint", "Effectivity on file: " + prov.effective));
    var dl = el("dl");
    pairs.forEach(function (p) {
      dl.appendChild(el("dt", "", p[0]));
      dl.appendChild(el("dd", "", p[1]));
    });
    card.appendChild(dl);
    card.appendChild(el("p", "verify", state.rates.verifyNotice));
    return card;
  }

  function drawRateTables() {
    var host = byId("rate-tables");
    clear(host);
    var r = state.rates;
    host.appendChild(rateCard("SSS contribution schedule", r.sss, [
      ["Rows in the schedule", r.sss.rows],
      ["Read against", "monthly compensation → monthly salary credit → the row's own peso columns"]
    ]));
    host.appendChild(rateCard("PhilHealth premium", r.philHealth, [
      ["Premium rate", r.philHealth.premiumRatePercent + "% of monthly basic salary"],
      ["Income floor", r.philHealth.incomeFloor],
      ["Income ceiling", r.philHealth.incomeCeiling],
      ["Employee's share of the premium", r.philHealth.employeeSharePercent + "%"]
    ]));
    host.appendChild(rateCard("Pag-IBIG (HDMF) contribution", r.pagIbig, [
      ["Employee rate up to " + r.pagIbig.lowerBandCeiling, r.pagIbig.employeeRateLowerPercent + "%"],
      ["Employee rate above it", r.pagIbig.employeeRateUpperPercent + "%"],
      ["Employer rate", r.pagIbig.employerRatePercent + "%"],
      ["Maximum fund salary", r.pagIbig.maximumFundSalary]
    ]));
    var wt = el("div", "rate-card");
    var h = el("h4");
    h.appendChild(document.createTextNode("BIR withholding tax, semi-monthly "));
    h.appendChild(el("span", "chip " + (r.withholding.verified ? "green" : "red"),
      r.withholding.verified ? "checked" : "not checked"));
    wt.appendChild(h);
    wt.appendChild(el("p", "hint", r.withholding.source));
    if (r.withholding.effective) wt.appendChild(el("p", "hint", "Effectivity on file: " + r.withholding.effective));
    var table = el("table", "board");
    table.appendChild(row(["Compensation over", "Tax", "Plus, on the excess"], "head"));
    r.withholding.table.forEach(function (b) {
      table.appendChild(row([num(b.over), num(b.fixedTax), num(b.ratePercent + "%")]));
    });
    var wrap = el("div", "tablewrap");
    wrap.appendChild(table);
    wt.appendChild(wrap);
    var dl = el("dl");
    dl.appendChild(el("dt", "", "13th-month pay and other benefits excluded, per year"));
    dl.appendChild(el("dd", "", r.withholding.annualBenefitExclusion));
    dl.appendChild(el("dt", "", "Daily-rate divisor (your own factor)"));
    dl.appendChild(el("dd", "", r.workingDaysPerYear + " days a year"));
    dl.appendChild(el("dt", "", "Contributions deducted"));
    dl.appendChild(el("dd", "", r.contributionHalfLabel));
    wt.appendChild(dl);
    wt.appendChild(el("p", "verify", r.verifyNotice));
    host.appendChild(wt);
  }

  /* ---------- employer ---------- */

  var EMPLOYER = [["c-name", "name"], ["c-address", "address"], ["c-tin", "tin"],
    ["c-sss", "sssEmployerNumber"], ["c-ph", "philHealthEmployerNumber"], ["c-pi", "pagIbigEmployerNumber"]];

  function drawEmployer() {
    EMPLOYER.forEach(function (p) { byId(p[0]).value = state.employer[p[1]] || ""; });
  }

  byId("employer-form").addEventListener("submit", function (ev) {
    ev.preventDefault();
    var body = {};
    EMPLOYER.forEach(function (p) { body[p[1]] = byId(p[0]).value; });
    api("PUT", "/api/employer", body)
      .then(function () { return loadState(); })
      .then(function () { flash("Employer saved.", "ok"); })
      .catch(fail);
  });

  /* ---------- people ---------- */

  function drawPeople() {
    var table = byId("people");
    clear(table);
    table.appendChild(row(["Name", "No.", "Position", "Monthly basic", "Contribution base", "On payroll", ""], "head"));
    if (!state.employees.length) {
      table.appendChild(row(["Nobody yet — add the people you pay.", "", "", "", "", "", ""], "none"));
      stack(table);
      return;
    }
    state.employees.forEach(function (e) {
      var tr = row([e.name, e.employeeNumber, e.position, num(e.monthlyBasicSalaryText),
        num(e.contributionBase > 0 ? e.contributionBaseText : "same as basic"),
        e.active ? "yes" : "no",
        button("Edit", function () { editEmployee(e); })], e.active ? "" : "off");
      table.appendChild(tr);
    });
    stack(table);
  }

  var EMPLOYEE = [["m-name", "name"], ["m-number", "employeeNumber"], ["m-position", "position"],
    ["m-sss", "sssNumber"], ["m-ph", "philHealthNumber"], ["m-pi", "pagIbigNumber"], ["m-tin", "tin"]];

  function editEmployee(e) {
    editing = e;
    byId("employee-panel").hidden = false;
    byId("employee-title").textContent = e ? e.name : "New employee";
    EMPLOYEE.forEach(function (p) { byId(p[0]).value = e ? (e[p[1]] || "") : ""; });
    byId("m-salary").value = e ? e.monthlyBasicSalaryText : "";
    byId("m-base").value = e && e.contributionBase > 0 ? e.contributionBaseText : "";
    byId("m-active").checked = e ? !!e.active : true;
    byId("delete-employee").hidden = !e;
    byId("employee-panel").scrollIntoView({ behavior: "smooth", block: "nearest" });
  }

  byId("new-employee").addEventListener("click", function () { editEmployee(null); });

  byId("employee-form").addEventListener("submit", function (ev) {
    ev.preventDefault();
    var body = { monthlyBasicSalary: byId("m-salary").value, contributionBase: byId("m-base").value,
      active: byId("m-active").checked };
    EMPLOYEE.forEach(function (p) { body[p[1]] = byId(p[0]).value; });
    var req = editing ? api("PUT", "/api/employee" + q({ id: editing.id }), body)
      : api("POST", "/api/employee", body);
    req.then(function () {
      byId("employee-panel").hidden = true;
      editing = null;
      return loadState();
    }).then(function () { flash("Saved.", "ok"); }).catch(fail);
  });

  byId("delete-employee").addEventListener("click", function () {
    if (!editing) return;
    api("DELETE", "/api/employee" + q({ id: editing.id }))
      .then(function () {
        byId("employee-panel").hidden = true;
        editing = null;
        return loadState();
      })
      .then(function () { flash("Deleted.", "ok"); })
      .catch(fail);
  });

  /* ---------- payroll ---------- */

  function periodKey() {
    var m = byId("p-month").value;
    if (!m) throw new Error("pick a month");
    return m + "-H" + byId("p-half").value;
  }

  byId("period-form").addEventListener("submit", function (ev) {
    ev.preventDefault();
    try { openPayroll(periodKey()); } catch (e) { fail(e); }
  });

  function openPayroll(key) {
    return api("GET", "/api/payroll" + q({ period: key }))
      .then(function (p) { payroll = p; drawPayroll(); })
      .catch(fail);
  }

  function refresh(p) { payroll = p; drawPayroll(); }

  /* Regular contribution + mandatory provident fund, in the rows and in the total. */
  function sssShown(c) {
    return c.sssEmployee + (c.sssProvidentEmployee === "0.00" ? "" : " + " + c.sssProvidentEmployee);
  }

  function drawPayroll() {
    byId("payroll-body").hidden = false;
    var v = byId("payroll-verdict");
    clear(v);
    v.className = "result-primary " + (payroll.posted ? "verdict-ok" : "");
    v.appendChild(el("div", "k", payroll.label + (payroll.posted ? " · posted " + payroll.postedOn : " · draft")));
    v.appendChild(el("div", "v", payroll.totals.net));
    v.appendChild(el("div", "sub", "net pay for " + payroll.payslips.length + " "
      + (payroll.payslips.length === 1 ? "person" : "people")
      + " · gross " + payroll.totals.gross
      + " · contributions withheld " + payroll.totals.employeeContributions
      + " · tax " + payroll.totals.tax
      + " · employer's share " + payroll.totals.employerContributions));

    byId("p-paydate").value = payroll.payDate || "";
    byId("post-payroll").hidden = payroll.posted;
    byId("reopen-payroll").hidden = !payroll.posted;
    byId("add-everyone").hidden = payroll.posted;

    var warn = byId("payroll-warnings");
    clear(warn);
    payroll.warnings.forEach(function (w) { warn.appendChild(el("li", "", w)); });

    var table = byId("register");
    clear(table);
    table.appendChild(row(["Employee", "Basic", "Unpaid", "Other earnings", "Gross", "SSS", "PhilHealth",
      "Pag-IBIG", "Taxable", "Tax", "Other", "Net", ""], "head"));
    payroll.payslips.forEach(function (s) {
      var tr = row([s.name, num(s.basicPay), num(s.absenceDeduction),
        num(s.otherEarnings), num(s.grossPay),
        num(sssShown(s.withheld)), num(s.withheld.philHealthEmployee), num(s.withheld.pagIbigEmployee),
        num(s.taxableCompensation), num(s.withholdingTax), num(s.otherDeductions), num(s.netPay),
        button("Open", function () { openEntry(s); })],
        selected === s.employeeId ? "sel" : "");
      table.appendChild(tr);
    });
    if (payroll.payslips.length) {
      table.appendChild(row(["Total", num(payroll.totals.basic), "", "", num(payroll.totals.gross),
        num(sssShown(payroll.contributions)), num(payroll.contributions.philHealthEmployee),
        num(payroll.contributions.pagIbigEmployee), num(payroll.totals.taxable), num(payroll.totals.tax),
        num(payroll.totals.otherDeductions), num(payroll.totals.net), ""], "tot"));
    }

    stack(table);

    var missing = byId("not-on-payroll");
    missing.textContent = payroll.notOnPayroll.length
      ? "Not on this payroll yet: " + payroll.notOnPayroll.map(function (m) { return m.name; }).join(", ")
      : "";
    byId("register-csv").href = "/api/register.csv" + q({ period: payroll.period });

    if (selected) {
      var still = payroll.payslips.filter(function (s) { return s.employeeId === selected; })[0];
      if (still) openEntry(still, true); else { selected = null; byId("entry-panel").hidden = true; }
    }
  }

  byId("paydate-form").addEventListener("submit", function (ev) {
    ev.preventDefault();
    api("PUT", "/api/payroll" + q({ period: payroll.period }), { payDate: byId("p-paydate").value })
      .then(refresh).then(function () { flash("Pay date saved.", "ok"); }).catch(fail);
  });

  byId("add-everyone").addEventListener("click", function () {
    api("POST", "/api/payroll/everyone" + q({ period: payroll.period }), {})
      .then(refresh).catch(fail);
  });

  byId("post-payroll").addEventListener("click", function () {
    api("POST", "/api/payroll/post" + q({ period: payroll.period }), {})
      .then(function (p) { refresh(p); flash("Payroll posted. It is frozen until you reopen it.", "ok"); })
      .catch(fail);
  });

  byId("reopen-payroll").addEventListener("click", function () {
    api("POST", "/api/payroll/reopen" + q({ period: payroll.period }), {})
      .then(function (p) { refresh(p); flash("Reopened.", "ok"); })
      .catch(fail);
  });

  /* ---------- one employee's cut-off ---------- */

  function openEntry(s, keep) {
    selected = s.employeeId;
    byId("entry-panel").hidden = false;
    byId("entry-title").textContent = s.name + " · " + payroll.label;
    if (!keep) {
      byId("e-absent").value = s.absentDays;
      byId("e-benefits").value = s.benefits === "0.00" ? "" : s.benefits;
      byId("e-note").value = s.note || "";
      lines.earnings = s.earnings.map(function (l) { return { label: l.label, amount: l.amountText, taxable: l.taxable }; });
      lines.deductions = s.deductions.map(function (l) { return { label: l.label, amount: l.amountText }; });
      drawLines();
    }
    drawBreakdown(s);
    Array.prototype.forEach.call(byId("entry-form").elements, function (f) { f.disabled = payroll.posted; });
    byId("remove-entry").disabled = payroll.posted;
  }

  function drawLines() {
    [["earnings", "earn-lines"], ["deductions", "deduct-lines"]].forEach(function (pair) {
      var kind = pair[0], host = byId(pair[1]);
      clear(host);
      if (!lines[kind].length) host.appendChild(el("p", "hint", "None."));
      lines[kind].forEach(function (l, i) {
        var r = el("div", "lines-row");
        var label = input(l.label, "", kind === "earnings" ? "Overtime" : "SSS salary loan");
        label.addEventListener("input", function () { l.label = label.value; });
        var amount = input(l.amount, "amount", "0.00");
        amount.addEventListener("input", function () { l.amount = amount.value; });
        r.appendChild(label);
        r.appendChild(amount);
        if (kind === "earnings") {
          var lab = el("label");
          var cb = el("input");
          cb.type = "checkbox";
          cb.checked = !!l.taxable;
          cb.addEventListener("change", function () { l.taxable = cb.checked; });
          lab.appendChild(cb);
          lab.appendChild(document.createTextNode("taxable"));
          r.appendChild(lab);
        }
        r.appendChild(button("Remove", function () { lines[kind].splice(i, 1); drawLines(); }, "drop"));
        host.appendChild(r);
      });
    });
  }

  byId("add-earning").addEventListener("click", function () {
    lines.earnings.push({ label: "", amount: "", taxable: true });
    drawLines();
  });
  byId("add-deduction").addEventListener("click", function () {
    lines.deductions.push({ label: "", amount: "" });
    drawLines();
  });

  byId("entry-form").addEventListener("submit", function (ev) {
    ev.preventDefault();
    var body = {
      absentDays: byId("e-absent").value,
      benefits: byId("e-benefits").value,
      note: byId("e-note").value,
      earnings: lines.earnings.filter(function (l) { return l.label.trim(); }),
      deductions: lines.deductions.filter(function (l) { return l.label.trim(); })
    };
    api("PUT", "/api/entry" + q({ period: payroll.period, employee: selected }), body)
      .then(function (p) { refresh(p); flash("Saved.", "ok"); })
      .catch(fail);
  });

  byId("remove-entry").addEventListener("click", function () {
    api("DELETE", "/api/entry" + q({ period: payroll.period, employee: selected }))
      .then(function (p) { selected = null; byId("entry-panel").hidden = true; refresh(p); })
      .catch(fail);
  });

  function drawBreakdown(s) {
    var host = byId("entry-breakdown");
    clear(host);
    if (s.draft) host.appendChild(el("p", "verify", "DRAFT — " + state.rates.verifyNotice));
    var table = el("table", "board");
    table.appendChild(row(["How this cut-off was worked out", ""], "head"));
    [["Basic pay for the cut-off", s.basicPay],
      ["Less unpaid days (" + s.absentDays + " × daily rate " + s.dailyRate + ")", s.absenceDeduction],
      ["Taxable earnings", s.taxableEarnings],
      ["Non-taxable earnings", s.nonTaxableEarnings],
      ["13th-month pay / other benefits", s.benefits],
      ["  of which taxable (" + s.benefitsYearToDate + " already used this year)", s.taxableBenefits],
      ["Gross pay", s.grossPay],
      ["SSS withheld (monthly salary credit " + s.monthlySalaryCredit + " on a base of " + s.statutoryBase + ")",
        s.withheld.sssEmployee],
      ["SSS provident fund withheld", s.withheld.sssProvidentEmployee],
      ["PhilHealth withheld", s.withheld.philHealthEmployee],
      ["Pag-IBIG withheld", s.withheld.pagIbigEmployee],
      ["Taxable compensation", s.taxableCompensation],
      ["Withholding tax", s.withholdingTax],
      ["Other deductions", s.otherDeductions],
      ["Net pay", s.netPay],
      ["Employer's share for the whole month", s.monthly.employerTotal]].forEach(function (p) {
      table.appendChild(row([p[0], num(p[1])]));
    });
    var wrap = el("div", "tablewrap");
    wrap.appendChild(table);
    host.appendChild(wrap);
    var open = el("a", "btn primary", "Open printable payslip");
    open.href = "/api/payslip.html" + q({ period: payroll.period, employee: s.employeeId });
    open.target = "_blank";
    open.rel = "noopener";
    var rowDiv = el("div", "btnrow");
    rowDiv.appendChild(open);
    host.appendChild(rowDiv);
  }

  /* ---------- remittance ---------- */

  byId("remittance-form").addEventListener("submit", function (ev) {
    ev.preventDefault();
    var m = byId("r-month").value;
    if (!m) { flash("pick a month", "bad"); return; }
    api("GET", "/api/remittance" + q({ month: m }))
      .then(function (r) { remittance = r; drawRemittance(); })
      .catch(fail);
  });

  function drawRemittance() {
    byId("remittance-body").hidden = false;
    var v = byId("remittance-verdict");
    clear(v);
    var ok = remittance.posted && remittance.ratesVerified;
    v.className = "result-primary " + (ok ? "verdict-ok" : "verdict-bad");
    v.appendChild(el("div", "k", remittance.label + (ok ? " · both cut-offs posted" : " · draft")));
    v.appendChild(el("div", "v", remittance.empty ? "nothing yet" : remittance.total.bothTotal));
    v.appendChild(el("div", "sub", "total contributions for the month · tax withheld "
      + remittance.totalTax + " · gross pay " + remittance.totalGross
      + (remittance.ratesVerified ? "" : " · the rate tables are NOT checked")
      + (remittance.posted ? "" : " · not every cut-off is posted")));

    var table = byId("remittance");
    clear(table);
    table.appendChild(row(["Employee", "SSS no.", "MSC", "SSS EE", "SSS ER", "PhilHealth no.", "PH EE",
      "PH ER", "Pag-IBIG no.", "HDMF EE", "HDMF ER", "TIN", "Tax"], "head"));
    remittance.rows.forEach(function (r) {
      var c = r.contributions;
      table.appendChild(row([r.name, r.sssNumber, num(r.monthlySalaryCredit),
        num(c.sssEmployeeTotal), num(c.sssEmployerTotal),
        r.philHealthNumber, num(c.philHealthEmployee), num(c.philHealthEmployer),
        r.pagIbigNumber, num(c.pagIbigEmployee), num(c.pagIbigEmployer), r.tin, num(r.taxWithheld)]));
    });
    if (!remittance.rows.length) {
      table.appendChild(row(["No payroll in this month yet.", "", "", "", "", "", "", "", "", "", "", "", ""], "none"));
    }

    stack(table);

    var filings = byId("filings");
    clear(filings);
    filings.appendChild(row(["Agency", "Check against", "Total to remit", "Authority on file"], "head"));
    remittance.filings.forEach(function (f) {
      filings.appendChild(row([f.agency, f.report, num(f.amount), f.authority]));
    });

    stack(filings);

    var notes = byId("filing-notes");
    clear(notes);
    remittance.filingNotes.forEach(function (n) { notes.appendChild(el("p", "hint", n)); });

    byId("remittance-html").href = "/api/remittance.html" + q({ month: remittance.month });
    byId("remittance-csv").href = "/api/remittance.csv" + q({ month: remittance.month });
  }

  /* ---------- quick check ---------- */

  byId("preview-form").addEventListener("submit", function (ev) {
    ev.preventDefault();
    api("GET", "/api/preview" + q({ monthly: byId("v-monthly").value }))
      .then(function (p) {
        var table = byId("preview");
        clear(table);
        var c = p.contributions;
        table.appendChild(row(["For a monthly compensation of " + p.monthlyCompensation, ""], "head"));
        [["SSS monthly salary credit", p.monthlySalaryCredit],
          ["SSS — employee", c.sssEmployeeTotal],
          ["SSS — employer (with EC)", c.sssEmployerTotal],
          ["PhilHealth — employee", c.philHealthEmployee],
          ["PhilHealth — employer", c.philHealthEmployer],
          ["Pag-IBIG — employee", c.pagIbigEmployee],
          ["Pag-IBIG — employer", c.pagIbigEmployer],
          ["Withheld from the employee, for the month", c.employeeTotal],
          ["Employer's cost on top, for the month", c.employerTotal]].forEach(function (pair) {
          table.appendChild(row([pair[0], num(pair[1])]));
        });
        table.appendChild(row(["These come straight from your rate file. " + p.verifyNotice, ""], "tot"));
      })
      .catch(fail);
  });

  /* ---------- start ---------- */

  loadState().then(function () {
    var today = state.today.slice(0, 7);
    byId("p-month").value = today;
    byId("r-month").value = today;
    byId("p-half").value = Number(state.today.slice(8, 10)) <= 15 ? "1" : "2";
    return openPayroll(today + "-H" + byId("p-half").value);
  }).catch(fail);
})();
