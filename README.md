# PH Semi-Monthly Payroll (SSS / PhilHealth / Pag-IBIG + withholding)

Semi-monthly Philippine payroll for a micro-employer: basic pay per cut-off, unpaid days, overtime and allowances, the three mandatory contributions and the BIR withholding tax, printable payslips, the payroll register, and one monthly remittance schedule to check against **My.SSS**, PhilHealth's **EPRS** and Pag-IBIG's **eSRS**, and to fill in **BIR Form 1601-C**.

**Every rate, bracket, ceiling and floor is a parameter in a rate file you edit — none of them is compiled into the program.** SSS, PhilHealth and HDMF reissue their schedules most years, so a table built into a payroll program is wrong within a year of being written. This one ships a *starter* file with every section marked `"verified": false`; until you have checked each table against the current circular and set it to `true`, every payslip is stamped **DRAFT** and no payroll can be posted.

Part of [Open MSME](https://sreenivas-sadhu-prabhakara.github.io/openmsme/) — open-source tools for micro and small businesses in India and the Philippines. Explainer: <https://sreenivas-sadhu-prabhakara.github.io/ph-semi-monthly-payroll-sss-philhealth/>

## What it does

- **One run per cut-off** — the 1st to the 15th, and the 16th to the end of the month. Basic pay for the half is half the monthly basic salary, with the odd centavo in the second half so the two halves total the month exactly.
- **Unpaid days** priced at the daily rate, which is the monthly salary × 12 ÷ *your own* working-days-per-year factor (a setting, because it depends on your workweek and paid rest days).
- **Earning lines** you type in — overtime, night differential, allowances, commission, back pay — each marked taxable or not. **Deduction lines** — SSS or Pag-IBIG salary loan, cash advance, uniform.
- **The three mandatory contributions** computed for the *month* from your rate file, then split across the two cut-offs the way your company does it (whole month in the first, whole month in the second, or half in each — an odd centavo falls in the second so the month still totals exactly).
- **Withholding tax** on each cut-off, from the semi-monthly table in your rate file — computed **after** the employee's mandatory contributions have come out of gross compensation, which is the step that is most often got backwards.
- **13th-month pay and other benefits** tracked against the yearly exclusion, counting what the same employee was already paid earlier in the calendar year, so only the excess is taxed.
- **Printable payslip** that shows every step, including which withholding bracket was used and which SSS row, so an employee can check it.
- **Payroll register** on screen and as CSV.
- **Monthly remittance schedule** — both cut-offs added together, per employee, with the SSS number, MSC, PhilHealth number, Pag-IBIG MID and TIN, and the totals for each agency. Printable, and as CSV.
- **Posting** freezes a cut-off. It keeps the salaries, the rates and the earlier 13th-month pay it was posted with, so a raise or a new rate file later does not change it. When reopening it would give somebody a different pay, the screen names them. Posting is refused on an empty run, without a pay date, while any payslip would pay out less than nothing, or while any rate table is still unverified.

Nothing is sent anywhere. No account, no telemetry, no update check, no third-party script or font, no connection to any agency's portal.

## Who it's for

Philippine micro-enterprises, bookkeepers, and the HR or admin person of a 5–50-person firm who runs semi-monthly payroll on a spreadsheet and loses a day a month to it.

## The named rules it implements

| What | Source named in the rate file |
| --- | --- |
| SSS contribution schedule: monthly compensation → monthly salary credit → employee, employer, EC and mandatory provident fund columns | SSS contribution schedule issued under the **Social Security Act of 2018 (RA 11199)** |
| PhilHealth premium: a rate on monthly basic salary between an income floor and an income ceiling, shared between employee and employer | PhilHealth premium contribution schedule under the **Universal Health Care Act (RA 11223)**, set by annual PhilHealth Circular |
| Pag-IBIG membership contribution: a lower and an upper employee rate either side of a band ceiling, an employer rate, and a maximum fund salary | HDMF membership contribution rates under the **Home Development Mutual Fund Law of 2009 (RA 9679)**, set by HDMF circular |
| Withholding tax on compensation, semi-monthly brackets: fixed tax + a rate on the excess | Revised withholding tax table under the **National Internal Revenue Code as amended by RA 10963 (TRAIN)**, implemented by **Revenue Regulations No. 11-2018**. The starter file carries the semi-monthly rows printed in its [Annex E](https://bir-cdn.bir.gov.ph/local/pdf/Annex%20E%20RR%2011-2018.pdf), effective 1 January 2023 and onwards (read 22 December 2026) |
| The employee's mandatory SSS, PhilHealth and Pag-IBIG contributions come out of gross compensation before the withholding table is read | Exclusions from gross income, **Section 32(B)** of the National Internal Revenue Code |
| **Not applied by this tool:** a minimum wage earner's basic, overtime, holiday, night differential and hazard pay is exempt from withholding tax | [Revenue Regulations No. 11-2018](https://bir-cdn.bir.gov.ph/local/pdf/RR%20No.%2011-2018.pdf), Section 2.78.1(B)(13) |
| 13th-month pay and other benefits excluded up to a yearly amount; the excess is taxable | **Section 32(B)** of the Code as amended by **RA 10963 (TRAIN)** — the amount is a parameter |
| SSS: the monthly figures to check against the electronic collection list and Payment Reference Number (PRN) made in the My.SSS employer account; the list is the one SSS calls R-3 | [SSS Citizen's Charter 2023](https://www.sss.gov.ph/wp-content/uploads/2025/03/7.d.-SSS-Citizens-Charter.pdf), services 72 and 73. A [Sweldo PH guide](https://sweldoph.com/guides/payroll-remittance-deadlines-2026) updated 18 November 2026 gives the same steps |
| PhilHealth: the monthly figures to check against the Statement of Premium Account (SPA) made in EPRS, where the RF-1 remittance report is also made | [PhilHealth Circular No. 027-2015](https://www.philhealth.gov.ph/circulars/2015/circ027-2015.pdf); the same guide for 2026 |
| Pag-IBIG: the monthly figures to check against the schedule sent through eSRS in Virtual Pag-IBIG for Employers. The Sweldo PH guide still calls that list the MCRF; the circular does not name the form. Branches take payment over the counter until about 21 February 2027, unless Pag-IBIG extends this; after that a PRN from eSRS comes first and earlier due dates apply | **Pag-IBIG Circular No. 499-2026**, effective 21 August 2026, as [reproduced by Grant Thornton](https://www.grantthornton.com.ph/technical-alerts/outsourcing-alert/2026/digitalization-of-employer-transactions-and-remittances-through-virtual-pag-ibig-via-the-electronic-submission-of-remittance-schedule-esrs-facility/) on 9 September 2026; the circular itself was not read |
| Tax withheld for the month | BIR **Form 1601-C**, monthly remittance return of income taxes withheld on compensation |

> **Verify against the current circular.** Every figure above lives in `payroll-rates.json`, not in the code. The withholding rows in the starter file are the BIR's printed ones. The SSS, PhilHealth and Pag-IBIG figures are placeholders *laid out so the tool runs* — they were not read off any circular, and the file says so on its first line. Open the current SSS, PhilHealth, HDMF and BIR issuances, check or replace the figures, write the circular number into each section's `effective` field, then set `"verified": true`.

**Filing deadlines are deliberately not in this tool.** The tool prints the amounts; use the due date shown in your own My.SSS, EPRS and Virtual Pag-IBIG accounts.

## If you used this tool before 22 December 2026

The starter rate file used to carry semi-monthly withholding rows worked out as the yearly table divided by 24. They are not the rows the BIR prints, and they take up to 7 centavos too much from each taxed person at each cut-off. Your rate file is yours, so an update does not change it. When it still has the old rows, the tool shows them beside the BIR's and one button replaces them. Nothing else in the file changes. Drafts, and a posted cut-off you reopen, are worked out with the table now in the file.

Earlier versions also worked a posted cut-off out again from today's salaries and rates, so a raise changed old payslips. This version freezes the cut-offs already posted at the figures they show the first time you start it with a checked rate file. Start it once **before** you change a salary or the rate file. If you gave somebody a raise after posting, compare the old payslips you printed with the ones it shows: the pay they were posted with was not stored, and it cannot be recovered from the data file.

## The rate file

`payroll-rates.json`, written next to the data file on the first run, or wherever `-rates` points. All amounts are **centavos** (whole numbers). Percentages are decimals, in quotes or not.

```jsonc
{
  "sss": {
    "verified": false,
    "source": "SSS contribution schedule issued under ... RA 11199 ... VERIFY ...",
    "effective": "unknown — write the circular number and its effectivity here",
    "columns": ["fromCompensation", "toCompensation", "monthlySalaryCredit", "employee",
                "employer", "employerEc", "providentEmployee", "providentEmployer"],
    "brackets": [[0, 524999, 500000, 25000, 50000, 1000, 0, 0], ...]
  },
  "philhealth": { "premiumRatePercent": "5.0", "incomeFloor": 1000000,
                  "incomeCeiling": 10000000, "employeeSharePercent": "50", ... },
  "pagibig":    { "lowerBandCeiling": 150000, "employeeRateLowerPercent": "1.0",
                  "employeeRateUpperPercent": "2.0", "employerRatePercent": "2.0",
                  "maximumFundSalary": 1000000, ... },
  "withholding": { "columns": ["over", "fixedTax", "ratePercent"],
                   "semiMonthly": [[0, 0, "0"], [1041700, 0, "15"], ...],
                   "annualBenefitExclusion": 9000000, ... },
  "factors": { "workingDaysPerYear": 313, "contributionHalf": "SECOND" }
}
```

One SSS row per row of the printed schedule, lowest first. `toCompensation: 0` means "and above" and is only allowed on the last row; compensation below the first row's floor uses the first row. Take the peso columns from the schedule rather than recomputing them — the schedule is the authority on its own rounding.

A rate file that cannot be read is an error, not a warning: the tool will not start on it, because a payroll run on a silently assumed rate is worse than one that will not start. It refuses a row with the wrong number of columns, a rate outside 0–100 per cent, a fractional centavo, an out-of-order schedule, and a withholding table that does not start at zero.

## Install and run

Java 21+ and Maven. No runtime dependencies — the JDK's built-in `com.sun.net.httpserver` only; JUnit 5 is test scope.

```sh
mvn -q package
java -jar target/ph-semi-monthly-payroll.jar
# options
java -jar target/ph-semi-monthly-payroll.jar -addr 127.0.0.1:8137 \
     -data ~/payroll.json -rates ~/payroll-rates.json
# tests
mvn -q test
```

Open <http://127.0.0.1:8080/>.

| Flag | Default | Meaning |
| --- | --- | --- |
| `-addr` | `127.0.0.1:8080` | Address to listen on (loopback only by default). |
| `-data` | `./ph-semi-monthly-payroll-data.json` | The local data file: employer, people, runs. |
| `-rates` | `./payroll-rates.json` | The rate file. Written from the bundled starter if it is not there. |

Data lives in that one JSON file, written atomically with owner-only permissions; a refused change is rolled back so memory and disk never disagree. Back it up by copying the file.

Layout: `src/main/java/openmsme/payroll/domain` (pure rules, no I/O) · `src/main/java/openmsme/payroll/app` (JSON, rate file, data store, HTTP server) · `src/main/resources/web` (the interface) · `src/main/resources/payroll-rates.json` (the starter rate file) · `docs/` (GitHub Pages explainer).

## Scope and accuracy

**A payroll calculator, not a filing service and not tax advice.** It computes from the figures in your rate file and from what you typed. In particular it does **not**:

- file or pay anything, or talk to any agency's portal;
- reproduce the 1601-C, the 2316 or any other form, or upload a list to a portal — it prints the figures on its own sheet, for checking;
- state a filing deadline;
- keep tables for earlier years — the starter withholding rows are for pay from 1 January 2023, and a cut-off before that needs the older table typed into the rate file;
- know who is a minimum wage earner. Their basic, overtime, holiday, night differential and hazard pay is exempt from withholding tax, but the tool taxes basic pay like anybody else's once a cut-off passes the first bracket. Leave "taxable" unticked on their overtime, holiday, night and hazard lines, and do not use this tool for one whose half-month basic pay is above that bracket;
- know your overtime, holiday, rest-day or night-differential premiums — work out the amount and enter it as an earning line;
- compute 13th-month pay for you — enter the amount; the tool only decides how much of it is inside the yearly exclusion;
- handle final pay, separation, back pay as a special case (enter them as lines), de minimis benefit ceilings, the annualised year-end adjustment, substituted filing, or the alphalist;
- decide what forms part of the contribution base. It reads the three schedules against the monthly basic salary unless you set a separate contribution base per employee;
- know whether contributions are still due in a month where somebody earned nothing — it computes them from the base you set.

Money is held as a whole number of centavos throughout; rates are applied through `BigDecimal` and rounded once, to the centavo, half up. No binary floating point touches money anywhere.

Apart from the withholding rows, the figures in the starter rate file are placeholders and **not** an official schedule. Each section is marked unchecked, and every printed sheet says so, until you confirm it. Check each against the current SSS, PhilHealth, HDMF and BIR issuance before you pay anybody.

## Licence

MIT. See [LICENSE](LICENSE).
